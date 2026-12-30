package io.gitlab.arturbosch.detekt.idea.engine

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.ProjectManager
import com.intellij.util.io.HttpRequests
import io.gitlab.arturbosch.detekt.idea.DetektBundle
import io.gitlab.arturbosch.detekt.idea.util.DetektLog
import io.gitlab.arturbosch.detekt.idea.util.restartAnalysis
import io.gitlab.arturbosch.detekt.idea.util.showNotification
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readLines

internal const val ENGINE_MANIFEST = "engine.txt"

private const val MAVEN_CENTRAL = "https://repo1.maven.org/maven2"

internal class EngineJar(val sha256: String, val path: String) {

    val name: String = path.substringAfterLast('/')
}

internal class EngineUnavailableException(message: String) : RuntimeException(message)

internal class EngineRuntime(private val directory: Path, private val cache: Path) {

    private val external: List<EngineJar> by lazy {
        val manifest = directory.resolve(ENGINE_MANIFEST)
        if (!manifest.exists()) return@lazy emptyList()
        manifest.readLines()
            .filter { it.isNotBlank() }
            .map { EngineJar(it.substringBefore(' '), it.substringAfter(' ')) }
    }

    fun missing(): List<EngineJar> = external.filterNot { cache.resolve(it.name).exists() }

    fun jars(): List<Path> = EngineLoader.runtimeJars(directory) + external.map { cache.resolve(it.name) }

    fun install(download: (String, Path) -> Unit) {
        cache.createDirectories()
        missing().forEach { jar ->
            val partial = Files.createTempFile(cache, "engine", ".part")
            try {
                download(jar.path, partial)
                check(sha256(partial) == jar.sha256) { "Checksum mismatch for ${jar.path}." }
                Files.move(partial, cache.resolve(jar.name), StandardCopyOption.REPLACE_EXISTING)
            } finally {
                partial.deleteIfExists()
            }
        }
    }

    private fun sha256(file: Path): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.readBytes()))
}

internal object EngineInstaller {

    private val running = ConcurrentHashMap.newKeySet<String>()
    private val failed = ConcurrentHashMap.newKeySet<String>()

    fun retryFailed() = failed.clear()

    fun status(release: String): String =
        DetektBundle.message(if (release in failed) "detekt.engine.failed" else "detekt.engine.pending")

    fun install(release: String, runtime: EngineRuntime) {
        if (release in failed || !running.add(release)) return
        val title = DetektBundle.message("detekt.engine.downloading", release)
        val task = object : Task.Backgroundable(null, title, true) {
            override fun run(indicator: ProgressIndicator) {
                runtime.install { path, target ->
                    indicator.checkCanceled()
                    HttpRequests.request("$MAVEN_CENTRAL/$path").saveToFile(target, indicator)
                }
            }

            override fun onSuccess() {
                DetektLog.info("downloaded detekt engine for Kotlin $release")
                ProjectManager.getInstance().openProjects.forEach { restartAnalysis(it) }
            }

            override fun onCancel() {
                failed.add(release)
            }

            override fun onThrowable(error: Throwable) {
                failed.add(release)
                DetektLog.warn("could not download detekt engine for Kotlin $release: $error")
                ProjectManager.getInstance().openProjects.forEach { showNotification(title, status(release), it) }
            }

            override fun onFinished() {
                running.remove(release)
            }
        }
        ApplicationManager.getApplication().invokeLater { task.queue() }
    }
}
