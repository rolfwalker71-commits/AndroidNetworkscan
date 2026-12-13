package ch.rolfwalker.networkscan.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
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

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { PlaceHeader(model, "Topologie") }
        if (root == null) {
            item { Cards.Topology() }
            item { Text("Noch keine Mesh-Daten. Zuerst unter «Geräte» scannen (mit Fritz!Box-Zugang).", Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium) }
            return@LazyColumn
        }
        item {
            Text(
                "${inv.mesh.nodes.size} Knoten · ${inv.mesh.links.size} Verbindungen · Stand ${fmtTime(inv.lastScan)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        val flat = ArrayList<TNode>()
        fun walk(t: TNode) { flat += t; if (t.node.uid !in collapsed) t.children.sortedBy { label(it.node).lowercase() }.sortedByDescending { it.children.size }.forEach(::walk) }
        walk(root)
        items(flat, key = { it.node.uid }) { t ->
            val open = t.node.uid !in collapsed
            MeshCard(inv, t, label(t.node), open) { if (open) collapsed += t.node.uid else collapsed -= t.node.uid }
        }
        if (orphans.isNotEmpty()) {
            item { SectionLabel("Ohne Verbindung zum Master (${orphans.size})") }
            items(orphans, key = { "o" + it.uid }) { Text(label(it), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** One node of the tree: indented card, hubs larger; the label on the right names the kind of link. */
@Composable
private fun MeshCard(inv: Inventory, t: TNode, name: String, open: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val master = t.depth == 0
    val hub = t.children.isNotEmpty()
    val container = if (master) scheme.primaryContainer else if (hub) scheme.surfaceContainerHigh else scheme.surfaceContainer
    val content = if (master) scheme.onPrimaryContainer else scheme.onSurface
    val dev = inv.devices.firstOrNull { d -> d.mac != null && d.mac in t.node.macs }
    val icon = when {
        master -> Glyph.router
        hub -> Glyph.wifi
        else -> categoryIcon(dev?.category.orEmpty())
    }
    val sub = listOfNotNull(
        if (hub) "${t.count()} darunter" + if (open) "" else " · eingeklappt" else null,
        t.node.model.takeIf { it.isNotBlank() && it != name },
        t.link?.let { l -> "↓ ${fmtRate(l.rx)} ↑ ${fmtRate(l.tx)}" + if (l.state != "CONNECTED") " · ${l.state}" else "" },
    ).joinToString(" · ")
    Card(
        Modifier.fillMaxWidth().padding(start = (minOf(t.depth, 4) * 20).dp),
        shape = if (hub) MaterialTheme.shapes.medium else MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = hub, onClick = onToggle).padding(horizontal = 14.dp, vertical = if (hub) 12.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Avatar(icon, if (hub) 40.dp else 32.dp, container = if (hub) scheme.surface else scheme.secondaryContainer)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = if (hub) FontWeight.Bold else FontWeight.Medium)
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = if (master) content else scheme.onSurfaceVariant)
            }
            t.link?.let { l ->
                if (l.type == "LAN") Pill("Kabel", container = scheme.tertiaryContainer, content = scheme.onTertiaryContainer)
                else Pill(if (l.type == "WLAN") "WLAN" else l.type, container = scheme.secondaryContainer, content = scheme.onSecondaryContainer)
            }
        }
    }
}

private fun nameOf(inv: Inventory, n: MeshNode): String {
    val dev = inv.devices.firstOrNull { d -> d.mac != null && d.mac in n.macs }
    return dev?.displayName?.takeIf { dev.customName.isNotBlank() || n.name.isBlank() } ?: n.name.ifBlank { dev?.displayName ?: n.uid }
}
