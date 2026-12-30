package io.gitlab.arturbosch.detekt.idea.engine

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.writeText

class EngineRuntimeTest {

    @TempDir
    lateinit var dir: Path

    private val bundled by lazy { dir.resolve("2.5.0").createDirectories() }
    private val release by lazy { dir.resolve("2.5.20-Beta1").createDirectories() }
    private val cache by lazy { dir.resolve("cache") }
    private val runtime by lazy { EngineRuntime(release, bundled, cache) }

    @Test
    fun onlyJarsThatAreNotBundledAreDownloaded() {
        val shared = bundled.resolve("shared-1.0.jar").createFile()
        val own = release.resolve("daetekt-engine.jar").createFile()
        manifest("g/shared/1.0/shared-1.0.jar", "g/core/2.0/core-2.0.jar")
        val downloaded = mutableListOf<String>()

        runtime.install { path, target ->
            downloaded += path
            target.writeText(path)
        }

        assertThat(downloaded).containsExactly("g/core/2.0/core-2.0.jar")
        assertThat(runtime.missing()).isEmpty()
        assertThat(runtime.jars()).containsExactlyInAnyOrder(own, shared, cache.resolve("core-2.0.jar"))
    }

    @Test
    fun corruptDownloadIsRejectedAndLeavesNothingBehind() {
        manifest("g/core/2.0/core-2.0.jar")

        assertThatThrownBy { runtime.install { _, target -> target.writeText("corrupt") } }
            .hasMessageContaining("Checksum mismatch")

        assertThat(cache.listDirectoryEntries()).isEmpty()
        assertThat(runtime.missing().map { it.name }).containsExactly("core-2.0.jar")
    }

    @Test
    fun runtimeWithoutManifestNeedsNoDownload() {
        val jar = release.resolve("detekt-core.jar").createFile()

        assertThat(runtime.missing()).isEmpty()
        assertThat(runtime.jars()).containsExactly(jar)
    }

    private fun manifest(vararg paths: String) {
        val lines = paths.map { path ->
            val digest = MessageDigest.getInstance("SHA-256").digest(path.toByteArray())
            "${HexFormat.of().formatHex(digest)} $path"
        }
        release.resolve(ENGINE_MANIFEST).writeText(lines.joinToString("\n"))
    }
}
