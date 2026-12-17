package dev.hermeskotlin.ui.sessions

import dev.hermeskotlin.core.sessions.SessionSummary

/** A chat as the list draws it: [nested] when it's a branch drawn under the chat it was branched from. */
internal data class NestedSession(val session: SessionSummary, val nested: Boolean)

/**
 * [sessions] with each branch moved under the chat it was branched from, when that chat is listed too: the parent
 * keeps its place, its branches follow it in their own order, indented. A chat whose parent isn't listed (or is an
 * earlier segment of its own compression lineage, which the gateway also reports as a parent) stays where it was.
 */
internal fun nestBranches(sessions: List<SessionSummary>): List<NestedSession> {
    if (sessions.size < 2) return sessions.map { NestedSession(it, nested = false) }
    // Every id a listed chat answers to, its lineage's included, mapped to that chat.
    val byId = HashMap<String, SessionSummary>()
    sessions.forEach { session ->
        byId[session.id] = session
        (listOfNotNull(session.lineageRootId) + session.lineageIds.orEmpty()).forEach { byId.putIfAbsent(it, session) }
    }
    fun parentOf(session: SessionSummary): SessionSummary? {
        val parentId = session.parentSessionId?.takeIf { it.isNotBlank() } ?: return null
        // A compression's earlier segment is this chat itself, not another one.
        if (parentId == session.lineageRootId || parentId in session.lineageIds.orEmpty()) return null
        return byId[parentId]?.takeIf { it.id != session.id }
    }
    val children = LinkedHashMap<String, MutableList<SessionSummary>>()
    val roots = ArrayList<SessionSummary>()
    sessions.forEach { session ->
        val parent = parentOf(session)
        if (parent == null) roots += session else children.getOrPut(parent.id) { mutableListOf() } += session
    }
    val out = ArrayList<NestedSession>(sessions.size)
    val placed = HashSet<String>()
    fun place(session: SessionSummary, nested: Boolean) {
        if (!placed.add(session.id)) return
        out += NestedSession(session, nested)
        // One level of indent: a branch of a branch sits beside its parent, not further in.
        children[session.id]?.forEach { place(it, nested = true) }
    }
    roots.forEach { place(it, nested = false) }
    // A cycle of parents (no root): keep those chats rather than lose them.
    sessions.forEach { place(it, nested = false) }
    return out
}
