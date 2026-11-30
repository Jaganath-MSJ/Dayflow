package com.dayflow.app.data

import android.content.Context
import com.dayflow.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

sealed class Cmd {
    object Water : Cmd()
    data class Start(val id: String) : Cmd()
    data class Create(val name: String, val items: List<String>) : Cmd()
    data class Added(val n: Int, val name: String) : Cmd()
    data class Unknown(val raw: String) : Cmd()
}

object Commands {
    suspend fun match(q: String): Moment? {
        val n = norm(q); var best: Moment? = null; var bs = 0
        Repo.dao.momentsOnce().forEach { m ->
            (listOf(m.name) + uncsv(m.aliases)).forEach { a ->
                val na = norm(a); if (na.isEmpty()) return@forEach
                val sc = when { n == na -> 100 + na.length; n.contains(na) -> 50 + na.length
                    na.contains(n) && n.length > 2 -> 20 + n.length; else -> 0 }
                if (sc > bs) { bs = sc; best = m }
            }
        }
        return if (bs >= 30) best else null
    }
    suspend fun suggestions(q: String): List<Moment> {
        val n = norm(q); if (n.isEmpty()) return emptyList()
        return Repo.dao.momentsOnce().filter { m -> norm(m.name).contains(n) || uncsv(m.aliases).any { norm(it).contains(n) } }.take(4)
    }
    suspend fun parse(raw: String): Cmd {
        val q = raw.trim(); val n = norm(q); if (n.isEmpty()) return Cmd.Unknown(raw)
        val cl = Regex("^\\s*(?:add\\s+)?checklist\\s+([^:]+):\\s*(.+)$", RegexOption.IGNORE_CASE).find(q)
        if (cl != null) {
            val target = cl.groupValues[1].trim()
            val items = cl.groupValues[2].split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val mo = match(target)
            if (mo != null) {
                val ex = Repo.dao.mitemsOnce().filter { it.momentId == mo.id }
                var order = (ex.maxOfOrNull { it.sortOrder } ?: -1) + 1; var added = 0
                items.forEach { txt -> if (ex.none { norm(it.text) == norm(txt) }) { Repo.dao.putMItem(MomentItem(uid(), mo.id, txt, order++)); added++ } }
                Repo.touch(); return Cmd.Added(added, mo.name)
            }
            return Cmd.Create(titleCase(target), items)
        }
        if (Regex("\\b(water|glass|glasses|hydrate)\\b").containsMatchIn(n)
            && !Regex("going|market|office|sleep|wake|walk up").containsMatchIn(n)) return Cmd.Water
        match(n)?.let { return Cmd.Start(it.id) }
        val pm = Regex("\\b(?:going to|off to|heading to|head to|visiting|to the|to|at)\\s+(.+)").find(n)
        if (pm != null) {
            val name = pm.groupValues[1].trim()
            val pl = Repo.dao.momentsOnce().filter { it.type == MomentType.Place }.find {
                norm(it.name).contains(name) || name.contains(norm(it.name)) || uncsv(it.aliases).any { a -> norm(a).contains(name) } }
            if (pl != null) return Cmd.Start(pl.id)
            return Cmd.Create(titleCase(name), emptyList())
        }
        return Cmd.Unknown(raw)
    }
}
