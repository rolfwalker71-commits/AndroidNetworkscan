package ch.rolfwalker.networkscan.probe

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/** Minimal XML tree (namespace prefixes stripped) for TR-064 / UPnP responses. */
class XNode(val name: String) {
    val children = mutableListOf<XNode>()
    var text = ""

    fun child(n: String) = children.firstOrNull { it.name == n }
    fun text(n: String) = child(n)?.text?.trim().orEmpty()

    fun find(n: String): XNode? {
        if (name == n) return this
        for (c in children) c.find(n)?.let { return it }
        return null
    }

    fun all(n: String, out: MutableList<XNode> = mutableListOf()): List<XNode> {
        if (name == n) out.add(this)
        children.forEach { it.all(n, out) }
        return out
    }
}

object XmlLite {
    fun parse(s: String): XNode {
        val p = Xml.newPullParser()
        p.setInput(StringReader(s))
        val root = XNode("#root")
        val stack = ArrayDeque<XNode>().apply { addLast(root) }
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    val n = XNode(p.name.substringAfter(':'))
                    stack.last().children.add(n)
                    stack.addLast(n)
                }
                XmlPullParser.TEXT -> stack.last().text += p.text
                XmlPullParser.END_TAG -> if (stack.size > 1) stack.removeLast()
            }
            ev = p.next()
        }
        return root
    }
}
