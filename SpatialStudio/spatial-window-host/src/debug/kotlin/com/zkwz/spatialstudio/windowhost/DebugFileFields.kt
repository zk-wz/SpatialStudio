package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString

/** Debug/tests invoke the standard field semantics, never a second product editing model. */
object DebugFileFields {
    fun nodes(root: View): Sequence<SemanticsNode> {
        fun views(view: View): Sequence<View> = sequence {
            yield(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
        }
        fun descendants(node: SemanticsNode): Sequence<SemanticsNode> = sequence {
            yield(node); node.children.forEach { yieldAll(descendants(it)) }
        }
        return views(root).mapNotNull { view ->
            view.javaClass.methods.firstOrNull { it.name == "getSemanticsOwner" && it.parameterCount == 0 }?.invoke(view) as? SemanticsOwner
        }.flatMap { descendants(it.rootSemanticsNode) }
    }
    fun field(root: View, tag: String) = nodes(root).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
    private fun editor(root: View, tag: String): SemanticsNode? {
        fun descendants(node: SemanticsNode): Sequence<SemanticsNode> = sequence { yield(node); node.children.forEach { yieldAll(descendants(it)) } }
        return field(root, tag)?.let { descendants(it).firstOrNull { child -> child.config.getOrNull(SemanticsActions.SetText)?.action != null } }
    }
    fun edit(root: View, tag: String, text: String, submit: Boolean): Boolean {
        val node = editor(root, tag) ?: return false
        node.config.getOrNull(SemanticsActions.RequestFocus)?.action?.invoke()
        if (node.config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(text)) != true) return false
        // The SDK places the tag on its decoration. Submit after its editor has recomposed.
        if (submit) root.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                editor(root, tag)?.config?.getOrNull(SemanticsActions.OnImeAction)?.action?.invoke()
                return true
            }
        })
        return true
    }
}
