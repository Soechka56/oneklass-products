import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.Exec
import org.gradle.kotlin.dsl.register
import ru.oneklass.products.plugin.ext.configureRootDetekt
import ru.oneklass.products.plugin.ext.configureSpotlessForRootProject

class RootPlugin : Plugin<Project> {

    override fun apply(target: Project) {
        require(target.path == ":") { "RootPlugin can only be applied to the root project." }
        target.configureSpotlessForRootProject()
        target.configureRootDetekt()
        target.registerGitHooksTask()
    }

    private fun Project.registerGitHooksTask() {
        tasks.register<Exec>("installGitHooks") {
            group = "oneklass"
            description = "Installs Android Git hooks for this clone"
            workingDir = rootDir
            commandLine("git", "config", "--local", "core.hooksPath", "android/scripts/git-hooks")
        }
    }
}
