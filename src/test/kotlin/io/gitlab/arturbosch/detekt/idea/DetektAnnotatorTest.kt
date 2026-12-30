package io.gitlab.arturbosch.detekt.idea

import com.intellij.openapi.components.service
import io.gitlab.arturbosch.detekt.idea.config.DetektPluginSettings
import io.gitlab.arturbosch.detekt.idea.engine.EngineUnavailableException
import io.gitlab.arturbosch.detekt.idea.engine.api.EngineFinding
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.copyTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.readText

class DetektAnnotatorTest : KotlinParsingTestCase() {

    private val poko: Path = Paths.get(requireNotNull(javaClass.classLoader.getResource("testData/Poko.kt")).toURI())

    @Test
    fun `test returns empty list when detekt is disabled`() {
        assertThat(runAnnotator(enabled = false)).isEmpty()
    }

    @Test
    fun bundledDetektReportsEmptyClassOnPoko() {
        assertThat(runAnnotator(enabled = true).map { it.ruleId }).contains("EmptyClassBlock")
    }

    @Test
    fun fileMovedAfterParsingIsSkipped(@TempDir dir: Path) {
        project.service<DetektPluginSettings>().enableDetekt = true
        val moved = dir.resolve("Poko.kt")
        poko.copyTo(moved)
        val psi = parseFile(moved)
        moved.deleteExisting()

        assertThat(DetektAnnotator().doAnnotate(psi).findings).isEmpty()
    }

    @Test
    fun analysisIsRetriedWhileDetektIsDownloading() {
        val service = ConfiguredService(project) { throw EngineUnavailableException("still downloading") }

        val outcome = service.execute(parseFile(poko), autoCorrect = false)

        assertThat(outcome.retryable).isTrue()
        assertThat(outcome.failure).isEqualTo("still downloading")
    }

    @ParameterizedTest
    @ValueSource(strings = ["AIAssistantSnippet.", "AIAssistantSnippet..", "fragment.kt", "Snippet.kt"])
    fun `test files that only exist in memory are not analyzed`(fileName: String) {
        project.service<DetektPluginSettings>().enableDetekt = true
        val psi = inMemoryFile(name = fileName, content = poko.readText())

        assertThat(ConfiguredService(project).execute(psi, autoCorrect = false).findings)
            .describedAs("findings of the direct analysis of in-memory file '%s'", fileName)
            .isEmpty()
        assertThat(DetektAnnotator().doAnnotate(psi).findings)
            .describedAs("findings of the annotator for in-memory file '%s'", fileName)
            .isEmpty()
    }

    private fun runAnnotator(enabled: Boolean): List<EngineFinding> {
        project.service<DetektPluginSettings>().enableDetekt = enabled
        return DetektAnnotator().doAnnotate(parseFile(poko)).findings
    }
}
