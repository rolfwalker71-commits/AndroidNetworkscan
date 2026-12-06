package ch.rolfwalker.networkscan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ch.rolfwalker.networkscan.AppModel
import ch.rolfwalker.networkscan.inventory.Inventory
import ch.rolfwalker.networkscan.inventory.Mesh
import ch.rolfwalker.networkscan.inventory.MeshLink
import ch.rolfwalker.networkscan.inventory.MeshNode

private class TNode(val node: MeshNode, val link: MeshLink?, val depth: Int) {
    val children = mutableListOf<TNode>()
    fun count(): Int = children.sumOf { 1 + it.count() }
}

/** Breadth-first tree from the master: every node hangs below the node it was reached from. */
private fun buildTree(mesh: Mesh): Pair<TNode?, List<MeshNode>> {
    if (mesh.nodes.isEmpty()) return null to emptyList()
    val byUid = mesh.nodes.associateBy { it.uid }
    val adj = HashMap<String, MutableList<MeshLink>>()
    mesh.links.forEach { adj.getOrPut(it.a) { mutableListOf() }.add(it); adj.getOrPut(it.b) { mutableListOf() }.add(it) }
    val rootNode = mesh.nodes.firstOrNull { it.role == "master" } ?: mesh.nodes.first()
    val root = TNode(rootNode, null, 0)
    val seen = hashSetOf(rootNode.uid)
    val queue = ArrayDeque(listOf(root))
    while (queue.isNotEmpty()) {
        val cur = queue.removeFirst()
        for (l in adj[cur.node.uid].orEmpty().sortedBy { if (it.type == "LAN") 0 else 1 }) {
            val other = byUid[if (l.a == cur.node.uid) l.b else l.a] ?: continue
            if (!seen.add(other.uid)) continue
            val t = TNode(other, l, cur.depth + 1)
            cur.children += t
            queue += t
        }
    }
    return root to mesh.nodes.filter { it.uid !in seen }
}

@Composable
fun TopologyScreen(model: AppModel, modifier: Modifier = Modifier) {
    val inv = model.inv
    val (root, orphans) = remember(inv.mesh) { buildTree(inv.mesh) }
    val collapsed = remember { mutableStateListOf<String>() }
    fun label(n: MeshNode) = nameOf(inv, n)

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (root == null) {
            item { Cards.Topology() }
            item { Text("Noch keine Mesh-Daten. Zuerst unter «Geräte» scannen (mit Fritz!Box-Zugang).", style = MaterialTheme.typography.bodyMedium) }
            return@LazyColumn
        }
        item {
            Text(
                "${inv.mesh.nodes.size} Knoten · ${inv.mesh.links.size} Verbindungen · Stand ${fmtTime(inv.lastScan)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        val flat = ArrayList<TNode>()
        fun walk(t: TNode) { flat += t; if (t.node.uid !in collapsed) t.children.sortedBy { label(it.node).lowercase() }.sortedByDescending { it.children.size }.forEach(::walk) }
        walk(root)
        items(flat, key = { it.node.uid }) { t ->
            val open = t.node.uid !in collapsed
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(enabled = t.children.isNotEmpty()) {
                    if (open) collapsed += t.node.uid else collapsed -= t.node.uid
                },
            ) {
                Box(Modifier.width((t.depth * 14).dp))
                Box(Modifier.width(4.dp).fillMaxHeight().background(linkColor(t.link)))
                Column(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
                    Text(
                        label(t.node) + if (t.children.isNotEmpty()) "  (${t.count()}${if (open) "" else " ▸"})" else "",
                        fontWeight = if (t.children.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    val sub = listOfNotNull(
                        t.node.model.takeIf { it.isNotBlank() && it != label(t.node) },
                        t.link?.let { l -> "${l.type} · ↓ ${fmtRate(l.rx)} ↑ ${fmtRate(l.tx)}" + if (l.state != "CONNECTED") " · ${l.state}" else "" },
                    ).joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (orphans.isNotEmpty()) {
            item { Text("Ohne Verbindung zum Master (${orphans.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp)) }
            items(orphans, key = { "o" + it.uid }) { Text(label(it), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun linkColor(l: MeshLink?): Color = when {
    l == null -> MaterialTheme.colorScheme.primary
    l.type == "LAN" -> MaterialTheme.colorScheme.tertiary
    l.state != "CONNECTED" -> MaterialTheme.colorScheme.outlineVariant
    else -> MaterialTheme.colorScheme.secondary
}

private fun nameOf(inv: Inventory, n: MeshNode): String {
    val dev = inv.devices.firstOrNull { d -> d.mac != null && d.mac in n.macs }
    return dev?.displayName?.takeIf { dev.customName.isNotBlank() || n.name.isBlank() } ?: n.name.ifBlank { dev?.displayName ?: n.uid }
}
