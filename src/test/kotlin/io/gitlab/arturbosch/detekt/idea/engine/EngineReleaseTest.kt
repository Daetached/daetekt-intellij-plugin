package io.gitlab.arturbosch.detekt.idea.engine

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.io.path.createDirectory

class EngineReleaseTest {

    private val releases = listOf("2.5.0", "2.5.20-Beta1")

    @ParameterizedTest
    @CsvSource(
        "2.3.21, 2.5.0",
        "2.5.0, 2.5.0",
        "2.5.0-RC, 2.5.0",
        "2.5.10, 2.5.20-Beta1",
        "2.5.20-Beta1, 2.5.20-Beta1",
        "2.5.20, 2.5.20-Beta1",
        "2.6.0, 2.5.20-Beta1",
        "unknown, 2.5.0",
    )
    fun firstEngineThatCoversTheKotlinVersionIsUsed(kotlinVersion: String, release: String) {
        assertThat(EngineLoader.releaseFor(kotlinVersion, releases)).isEqualTo(release)
    }

    @Test
    fun newestStableEngineIsUsedWithoutAKotlinVersion() {
        assertThat(EngineLoader.releaseFor(null, releases)).isEqualTo("2.5.0")
        assertThat(EngineLoader.releaseFor(null, listOf("2.5.20-Beta1"))).isEqualTo("2.5.20-Beta1")
    }

    @Test
    fun releasesAreOrderedByVersionNumber(@TempDir runtime: Path) {
        listOf("2.5.20-Beta1", "2.5.0", "2.5.3").forEach { runtime.resolve(it).createDirectory() }

        assertThat(EngineLoader.releasesIn(runtime)).containsExactly("2.5.0", "2.5.3", "2.5.20-Beta1")
    }
}
