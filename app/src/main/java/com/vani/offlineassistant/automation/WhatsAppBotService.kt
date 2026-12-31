package com.vani.offlineassistant.automation

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Automated WhatsApp sender that opens a target person or group, types the message,
 * taps Send, and closes WhatsApp cleanly via GLOBAL_ACTION_HOME.
 * Never runs unless WhatsAppTaskQueue has an active user-initiated task.
 */
class WhatsAppBotService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    @Volatile
    private var busy = false

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (WhatsAppTaskQueue.step == WhatsAppTaskQueue.Step.IDLE) return

        if (WhatsAppTaskQueue.isTimedOut()) {
            WhatsAppTaskQueue.reset()
            return
        }

        val pkg = event?.packageName?.toString() ?: return
        if (pkg != WhatsAppTaskQueue.targetPackage) return
        if (busy) return

        busy = true
        val delay = when (WhatsAppTaskQueue.step) {
            WhatsAppTaskQueue.Step.PICK_CHAT -> 520L
            WhatsAppTaskQueue.Step.TYPE_MESSAGE -> 380L
            WhatsAppTaskQueue.Step.CLICK_SEND -> 320L
            else -> 280L
        }

        handler.postDelayed({
            try {
                val root = rootInActiveWindow
                if (root != null) {
                    processStep(root, pkg)
                }
            } finally {
                busy = false
            }
        }, delay)
    }

    private fun processStep(root: AccessibilityNodeInfo, pkg: String) {
        when (WhatsAppTaskQueue.step) {
            WhatsAppTaskQueue.Step.OPEN_SEARCH -> {
                // Support both modern WhatsApp search bar and classic toolbar search icon
                val searchNode = findFirstByIds(
                    root,
                    listOf(
                        "$pkg:id/my_search_bar",
                        "$pkg:id/search_bar_inner_cardview",
                        "$pkg:id/menuitem_search",
                        "$pkg:id/search_icon"
                    )
                ) ?: findByDescOrText(root, listOf("search", "ask meta ai"))

                if (searchNode != null) {
                    if (searchNode.isEditable) {
                        setNodeText(searchNode, WhatsAppTaskQueue.targetName)
                        WhatsAppTaskQueue.step = WhatsAppTaskQueue.Step.PICK_CHAT
                    } else {
                        clickClickableParent(searchNode)
                        WhatsAppTaskQueue.step = WhatsAppTaskQueue.Step.TYPE_TARGET
                    }
                }
            }

            WhatsAppTaskQueue.Step.TYPE_TARGET -> {
                val searchField = findFirstByIds(
                    root,
                    listOf("$pkg:id/search_src_text", "$pkg:id/search_input", "$pkg:id/search_bar_text")
                ) ?: findEditableNode(root)

                if (searchField != null) {
                    setNodeText(searchField, WhatsAppTaskQueue.targetName)
                    WhatsAppTaskQueue.step = WhatsAppTaskQueue.Step.PICK_CHAT
                }
            }

            WhatsAppTaskQueue.Step.PICK_CHAT -> {
                val target = WhatsAppTaskQueue.targetName.trim()
                val chatRows = root.findAccessibilityNodeInfosByViewId("$pkg:id/conversations_row_contact_name")
                val preferred = chatRows.firstOrNull { node ->
                    node.text?.toString()?.contains(target, ignoreCase = true) == true
                } ?: chatRows.firstOrNull()

                val fallbackMatch = if (preferred == null) {
                    root.findAccessibilityNodeInfosByText(target)
                        .firstOrNull { !it.isEditable && it.className?.toString()?.contains("EditText") != true }
                } else null

                val nodeToClick = preferred ?: fallbackMatch
                if (nodeToClick != null) {
                    clickClickableParent(nodeToClick)
                    WhatsAppTaskQueue.step = WhatsAppTaskQueue.Step.TYPE_MESSAGE
                }
            }

            WhatsAppTaskQueue.Step.TYPE_MESSAGE -> {
                val msgEntry = findFirstByIds(root, listOf("$pkg:id/entry")) ?: findEditableNode(root)
                if (msgEntry != null) {
                    setNodeText(msgEntry, WhatsAppTaskQueue.messageText)
                    WhatsAppTaskQueue.step = WhatsAppTaskQueue.Step.CLICK_SEND
                }
            }

            WhatsAppTaskQueue.Step.CLICK_SEND -> {
                val entryNode = findFirstByIds(root, listOf("$pkg:id/entry"))
                val entryText = entryNode?.text?.toString().orEmpty()
                if (entryNode != null && entryText.isBlank() && WhatsAppTaskQueue.messageText.isNotBlank()) {
                    setNodeText(entryNode, WhatsAppTaskQueue.messageText)
                    return
                }

                val sendBtn = findFirstByIds(root, listOf("$pkg:id/send"))
                    ?: findByDescOrText(root, listOf("send"))

                if (sendBtn != null && sendBtn.isEnabled) {
                    clickClickableParent(sendBtn)
                    WhatsAppTaskQueue.step = WhatsAppTaskQueue.Step.CLOSING
                    val shouldGoHome = WhatsAppTaskQueue.returnHomeAfterSend
                    handler.postDelayed({
                        if (shouldGoHome) {
                            performGlobalAction(GLOBAL_ACTION_HOME)
                        } else {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                        }
                        WhatsAppTaskQueue.reset()
                    }, 700L)
                }
            }

            else -> Unit
        }
    }

    private fun findFirstByIds(root: AccessibilityNodeInfo, ids: List<String>): AccessibilityNodeInfo? {
        for (id in ids) {
            val found = root.findAccessibilityNodeInfosByViewId(id)
            if (!found.isNullOrEmpty()) return found.first()
        }
        return null
    }

    private fun findByDescOrText(node: AccessibilityNodeInfo, keywords: List<String>): AccessibilityNodeInfo? {
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        val text = node.text?.toString()?.lowercase().orEmpty()
        if (keywords.any { k -> desc == k || desc.contains(k) || text.contains(k) }) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val hit = findByDescOrText(child, keywords)
            if (hit != null) return hit
        }
        return null
    }

    private fun findEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable || node.className?.toString()?.contains("EditText") == true) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val hit = findEditableNode(child)
            if (hit != null) return hit
        }
        return null
    }

    private fun setNodeText(node: AccessibilityNodeInfo, text: String) {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun clickClickableParent(node: AccessibilityNodeInfo) {
        var cur: AccessibilityNodeInfo? = node
        while (cur != null) {
            if (cur.isClickable) {
                cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                return
            }
            cur = cur.parent
        }
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    override fun onInterrupt() {
        WhatsAppTaskQueue.reset()
    }
}
