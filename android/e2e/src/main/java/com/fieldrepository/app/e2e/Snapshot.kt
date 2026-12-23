package com.fieldrepository.app.e2e

import android.graphics.Rect
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream

internal class Node(
    val text: String,
    val desc: String,
    val cls: String,
    val pkg: String,
    val bounds: Rect,
    val clickable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val parent: Node?,
) {
    val children = mutableListOf<Node>()

    fun tree(): Sequence<Node> = sequence {
        yield(this@Node)
        children.forEach { yieldAll(it.tree()) }
    }

    val label: String
        get() = tree().map { it.text.trim() }.firstOrNull { it.isNotEmpty() } ?: desc.trim()

    val title: String
        get() = tree().map { it.text.trim() }.firstOrNull { text -> text.length >= 2 && text.any { it.isLetter() } } ?: label

    val key: String
        get() = label.substringBefore(", ").trim()

    fun called(name: String): Boolean =
        text.trim() == name || desc.trim() == name || text.split(", ").any { it.trim() == name }
}

internal class Snapshot(val xml: ByteArray, app: String) {
    val roots: List<Node> = parse(xml)
    val windows: List<Node> = roots.filter { it.pkg == app }
    val nodes: List<Node> = windows.flatMap { it.tree().toList() }
    val texts: List<String> = nodes.map { it.text.trim() }.filter { it.isNotEmpty() }
    val words: List<String> = nodes.flatMap { listOf(it.text.trim(), it.desc.trim()) }.filter { it.isNotEmpty() }
    val dialog: Boolean get() = windows.size > 1

    fun named(name: String): List<Node> = nodes.filter { it.called(name) }

    fun says(pattern: Regex): String? = words.firstOrNull { pattern.containsMatchIn(it) }

    fun overlap(other: Snapshot): Double {
        val mine = texts.toSet()
        val theirs = other.texts.toSet()
        val smaller = minOf(mine.size, theirs.size)
        return if (smaller == 0) 0.0 else mine.intersect(theirs).size.toDouble() / smaller
    }

    private companion object {
        val BOUNDS = Regex("""\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

        fun parse(xml: ByteArray): List<Node> {
            if (xml.isEmpty()) return emptyList()
            val parser = Xml.newPullParser()
            parser.setInput(ByteArrayInputStream(xml), "UTF-8")
            val roots = mutableListOf<Node>()
            val stack = ArrayDeque<Node>()
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.name != "node") continue
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> {
                        val parent = stack.lastOrNull()
                        val node = Node(
                            text = parser.getAttributeValue(null, "text").orEmpty(),
                            desc = parser.getAttributeValue(null, "content-desc").orEmpty(),
                            cls = parser.getAttributeValue(null, "class").orEmpty(),
                            pkg = parser.getAttributeValue(null, "package").orEmpty(),
                            bounds = rect(parser.getAttributeValue(null, "bounds").orEmpty()),
                            clickable = parser.getAttributeValue(null, "clickable") == "true",
                            checkable = parser.getAttributeValue(null, "checkable") == "true",
                            checked = parser.getAttributeValue(null, "checked") == "true",
                            parent = parent,
                        )
                        if (parent == null) roots += node else parent.children += node
                        stack.addLast(node)
                    }
                    XmlPullParser.END_TAG -> stack.removeLastOrNull()
                }
            }
            return roots
        }

        fun rect(value: String): Rect {
            val match = BOUNDS.find(value) ?: return Rect()
            val (left, top, right, bottom) = match.destructured
            return Rect(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
        }
    }
}
