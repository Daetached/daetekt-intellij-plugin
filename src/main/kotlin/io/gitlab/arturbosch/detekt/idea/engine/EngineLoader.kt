package io.gitlab.arturbosch.detekt.idea.engine

import com.intellij.openapi.application.PathManager
import io.gitlab.arturbosch.detekt.idea.DETEKT
import io.gitlab.arturbosch.detekt.idea.engine.api.DetektEngine
import io.gitlab.arturbosch.detekt.idea.util.DetektLog
import java.net.URI
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.ServiceLoader
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.name

const val DETEKT_RUNTIME_PROPERTY = "daetekt.detekt.runtime"

private const val ENGINE_API_PACKAGE = "io.gitlab.arturbosch.detekt.idea.engine.api."

object EngineLoader {

    private val engines = ConcurrentHashMap<String, DetektEngine>()
    private val releases by lazy { releasesIn(runtimeDirectory()) }

    fun engineFor(kotlinVersion: String?): DetektEngine {
        val wanted = releaseFor(kotlinVersion, releases)
        if (isInstalled(wanted)) return loaded(wanted)
        val fallback = releases.lastOrNull { isInstalled(it) }
        if (kotlinVersion == null && fallback != null) return loaded(fallback)
        EngineInstaller.install(wanted, runtimeOf(wanted))
        return loaded(fallback ?: throw EngineUnavailableException(EngineInstaller.status(wanted)))
    }

    private fun isInstalled(release: String): Boolean =
        engines.containsKey(release) || runtimeOf(release).missing().isEmpty()

    private fun loaded(release: String): DetektEngine = engines.computeIfAbsent(release) {
        DetektLog.info("loading detekt engine for Kotlin $release")
        load(runtimeOf(release).jars(), EngineLoader::class.java.classLoader)
    }

    private fun runtimeOf(release: String) = EngineRuntime(
        directory = runtimeDirectory().resolve(release),
        cache = Path(PathManager.getSystemPath(), "daetekt", "engines"),
    )

    internal fun releasesIn(runtime: Path): List<String> {
        require(runtime.isDirectory()) { "detekt runtime directory $runtime does not exist." }
        return Files.list(runtime).use { paths -> paths.filter { it.isDirectory() }.map { it.name }.toList() }
            .sortedBy { numberOf(it) }
            .also { require(it.isNotEmpty()) { "detekt runtime directory $runtime holds no engine." } }
    }

    internal fun releaseFor(kotlinVersion: String?, releases: List<String>): String {
        val wanted = kotlinVersion?.let(::numberOf) ?: return releases.lastOrNull { '-' !in it } ?: releases.last()
        return releases.firstOrNull { release -> numberOf(release)?.let { it >= wanted } == true } ?: releases.last()
    }

    private fun numberOf(version: String): KotlinVersion? {
        val parts = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: return null }
        return if (parts.size >= 2) KotlinVersion(parts[0], parts[1], parts.getOrElse(2) { 0 }) else null
    }

    fun load(jars: List<Path>, apiLoader: ClassLoader): DetektEngine {
        val loader = EngineClassLoader(jars, apiLoader)
        return ServiceLoader.load(DetektEngine::class.java, loader).single()
    }

    internal fun runtimeJars(runtime: Path): List<Path> {
        require(runtime.isDirectory()) { "detekt runtime directory $runtime does not exist." }
        return Files.list(runtime).use { paths -> paths.filter { it.extension == "jar" }.sorted().toList() }
    }

    private fun runtimeDirectory(): Path {
        System.getProperty(DETEKT_RUNTIME_PROPERTY)?.let { return Path(it) }
        return pluginRoot(ownJar()).resolve(DETEKT)
    }

    private fun ownJar(): Path {
        val anchor = EngineLoader::class.java.name.replace('.', '/') + ".class"
        val url = requireNotNull(EngineLoader::class.java.classLoader.getResource(anchor)) { "Missing $anchor" }
        return Paths.get(URI(url.toString().removePrefix("jar:").substringBefore("!/")))
    }

    internal fun pluginRoot(pluginJar: Path): Path = pluginJar.parent.parent
}

internal class EngineClassLoader(jars: List<Path>, private val apiLoader: ClassLoader) :
    URLClassLoader(jars.map { it.toUri().toURL() }.toTypedArray(), getPlatformClassLoader()) {

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (name.startsWith(ENGINE_API_PACKAGE)) {
            return apiLoader.loadClass(name)
        }
        return super.loadClass(name, resolve)
    }
}
