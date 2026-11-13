package com.bivouac.app.ui.route

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import org.osmdroid.views.MapView

/**
 * RIC-258 (lot R2) : les étiquettes sont dessinées sur le canevas de la carte (overlay) : sans cette aide,
 * TalkBack n'aurait rien à lire ni à activer. Un nœud virtuel par étiquette, décrit par
 * `route_variant_take_description`, dont l'activation retient l'itinéraire comme le toucher. Les
 * rectangles sont ceux du dernier dessin de l'overlay ; aucun nœud en mode Insérer ou Déplacer (les
 * étiquettes ne se touchent pas alors). Ce n'est pas androidx.customview (absent du projet) : le
 * fournisseur de nœuds du framework, à la main.
 *
 * À PROUVER SUR APPAREIL avec TalkBack : rien de ceci ne se vérifie en JVM.
 */
internal class VariantLabelsAccessibility(
    private val host: MapView,
    private val labels: () -> VariantLabelsOverlay?,
    private val touchable: () -> Boolean,
    private val onTake: (LabelTarget) -> Unit,
) : View.AccessibilityDelegate() {

    private fun targets(): List<LabelTarget> = if (touchable()) labels()?.targets.orEmpty() else emptyList()

    private val provider = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            if (virtualViewId == View.NO_ID) {
                val info = AccessibilityNodeInfo.obtain(host)
                host.onInitializeAccessibilityNodeInfo(info)
                targets().indices.forEach { info.addChild(host, it) }
                return info
            }
            val target = targets().getOrNull(virtualViewId) ?: return null
            val info = AccessibilityNodeInfo.obtain(host, virtualViewId)
            info.setParent(host)
            info.packageName = host.context.packageName
            info.className = "android.widget.Button"
            info.contentDescription = labels()?.descriptions?.getOrNull(virtualViewId).orEmpty()
            val inParent = Rect(target.box.left.toInt(), target.box.top.toInt(), target.box.right.toInt(), target.box.bottom.toInt())
            @Suppress("DEPRECATION")
            info.setBoundsInParent(inParent)
            val location = IntArray(2).also { host.getLocationOnScreen(it) }
            info.setBoundsInScreen(Rect(inParent).apply { offset(location[0], location[1]) })
            info.isVisibleToUser = true
            info.isEnabled = true
            info.isClickable = true
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            return info
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (virtualViewId == View.NO_ID) return host.performAccessibilityAction(action, arguments)
            if (action != AccessibilityNodeInfo.ACTION_CLICK) return false
            val target = targets().getOrNull(virtualViewId) ?: return false
            onTake(target)
            return true
        }
    }

    override fun getAccessibilityNodeProvider(host: View): AccessibilityNodeProvider = provider

    /** À appeler après chaque rendu : les étiquettes ont pu changer. */
    fun labelsChanged() {
        host.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }
}
