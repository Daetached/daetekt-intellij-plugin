package io.gitlab.arturbosch.detekt.idea.util

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import io.gitlab.arturbosch.detekt.idea.DetektResults
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

private val restartWithReason: Method? = runCatching {
    DaemonCodeAnalyzer::class.java.getMethod("restart", PsiFile::class.java, Any::class.java)
}.getOrNull()

private val restartWithoutReason: Method by lazy {
    DaemonCodeAnalyzer::class.java.getMethod("restart", PsiFile::class.java)
}

fun restartHighlighting(file: PsiFile, reason: String) {
    val analyzer = DaemonCodeAnalyzer.getInstance(file.project)
    try {
        if (restartWithReason != null) {
            restartWithReason.invoke(analyzer, file, reason)
        } else {
            restartWithoutReason.invoke(analyzer, file)
        }
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
}

fun restartAnalysis(project: Project) {
    DetektResults.invalidate()
    val psiManager = PsiManager.getInstance(project)
    FileEditorManager.getInstance(project).openFiles
        .mapNotNull { psiManager.findFile(it) }
        .forEach { restartHighlighting(it, "detekt settings changed") }
}

private val SHOWN_PROBLEMS_KEY = Key.create<List<String>>("detekt.shownProblems")

fun showNotificationOnce(problems: List<String>, project: Project) {
    if (markProblemsShown(problems, project)) showNotification(problems, project)
}

internal fun markProblemsShown(problems: List<String>, project: Project): Boolean = synchronized(SHOWN_PROBLEMS_KEY) {
    val changed = project.getUserData(SHOWN_PROBLEMS_KEY) != problems
    if (changed) project.putUserData(SHOWN_PROBLEMS_KEY, problems)
    changed
}

fun clearShownProblems(project: Project) {
    project.putUserData(SHOWN_PROBLEMS_KEY, null)
}
