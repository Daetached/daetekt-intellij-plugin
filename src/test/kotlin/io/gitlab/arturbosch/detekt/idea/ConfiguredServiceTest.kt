package io.gitlab.arturbosch.detekt.idea

import com.intellij.openapi.components.service
import io.gitlab.arturbosch.detekt.idea.config.DetektPluginSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile

class ConfiguredServiceTest : MockProjectTestCase() {

    @Test
    fun `non configured plugin has no problems`() {
        val service = ConfiguredService(project, FakeDetektEngine())

        val problems = service.validate()

        assertThat(problems).isEmpty()
    }

    @Test
    fun `invalid config found`() {
        val settings = project.service<DetektPluginSettings>()
        settings.configurationFilePaths = mutableListOf("example")

        val problems = ConfiguredService(project, FakeDetektEngine()).validate()

        assertThat(problems).hasSize(1)
        assertThat(problems.first()).contains("Configuration file")
        assertThat(problems.first()).contains("does not exist")
    }

    @Test
    fun `invalid baseline file found`() {
        val settings = project.service<DetektPluginSettings>()
        settings.baselinePath = "example"

        val problems = ConfiguredService(project, FakeDetektEngine()).validate()

        assertThat(problems).hasSize(1)
        assertThat(problems.first()).contains("baseline file")
        assertThat(problems.first()).contains("does not exist")
    }

    @Test
    fun `invalid plugin found`() {
        val settings = project.service<DetektPluginSettings>()
        settings.pluginJarPaths = mutableListOf("example")

        val problems = ConfiguredService(project, FakeDetektEngine()).validate()

        assertThat(problems).hasSize(1)
        assertThat(problems.first()).contains("Plugin jar")
        assertThat(problems.first()).contains("does not exist")
    }

    @Test
    fun everyJarInPluginDirectoryReachesTheEngineAlongsideExplicitJars(@TempDir dir: Path) {
        val pluginDir = dir.resolve("plugins").createDirectories()
        val first = pluginDir.resolve("a.jar").createFile()
        val second = pluginDir.resolve("b.jar").createFile()
        pluginDir.resolve("notes.txt").createFile()
        val explicit = dir.resolve("c.jar").createFile()
        val settings = project.service<DetektPluginSettings>()
        settings.pluginJarsDirectory = pluginDir.toString()
        settings.pluginJarPaths = listOf(explicit.toString(), first.toString())
        val engine = FakeDetektEngine()

        ConfiguredService(project, engine).execute("val x = 1", "Main.kt", autoCorrect = false)

        assertThat(engine.requests.single().pluginPaths).containsExactlyInAnyOrder(explicit, first, second)
    }

    @Test
    fun missingPluginDirectoryIsAProblem(@TempDir dir: Path) {
        project.service<DetektPluginSettings>().pluginJarsDirectory = dir.resolve("not-built-yet").toString()

        val problems = ConfiguredService(project, FakeDetektEngine()).validate()

        assertThat(problems.single()).contains("Plugin jars directory").contains("does not exist")
    }

    @Test
    fun formattingAndRuleTogglesReachTheEngine() {
        val settings = project.service<DetektPluginSettings>()
        settings.enableFormatting = true
        settings.enableAllRules = true
        settings.buildUponDefaultConfig = false
        val engine = FakeDetektEngine()

        ConfiguredService(project, engine).execute("val x = 1", "Main.kt", autoCorrect = true)

        val request = engine.requests.single()
        assertThat(request.enableFormatting).isTrue()
        assertThat(request.activateAllRules).isTrue()
        assertThat(request.buildUponDefaultConfig).isFalse()
        assertThat(request.autoCorrect).isTrue()
    }

    @Test
    fun engineIsChosenByTheKotlinStdlibOnTheClasspath() {
        val requested = mutableListOf<String?>()
        val service = ConfiguredService(project) { kotlinVersion ->
            requested += kotlinVersion
            FakeDetektEngine()
        }
        val classpath = listOf(Path("kotlin-stdlib-jdk8-1.9.0.jar"), Path("kotlin-stdlib-2.5.20-Beta1.jar"))

        service.execute("val x = 1", "Main.kt", autoCorrect = false, compile = CompileContext(classpath, null))
        service.execute("val x = 1", "Main.kt", autoCorrect = false)

        assertThat(requested).containsExactly("2.5.20-Beta1", null)
    }
}
