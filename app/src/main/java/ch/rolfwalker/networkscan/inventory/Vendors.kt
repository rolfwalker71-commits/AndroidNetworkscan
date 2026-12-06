package ch.rolfwalker.networkscan.inventory

import android.content.Context
import java.io.FileNotFoundException

/**
 * Manufacturer from the MAC prefix (IEEE OUI list, bundled as assets/oui.tsv: "AABBCC<TAB>Vendor" per line).
 * Without that file only the name/service rules below work.
 */
object Oui {
    fun load(ctx: Context): Map<String, String> = try {
        ctx.assets.open("oui.tsv").bufferedReader().useLines { lines ->
            val m = HashMap<String, String>(40_000)
            lines.forEach { l -> val i = l.indexOf('\t'); if (i == 6) m[l.substring(0, 6)] = l.substring(7) }
            m
        }
    } catch (e: FileNotFoundException) { emptyMap() }

    fun lookup(oui: Map<String, String>, mac: String?): String? {
        if (mac == null || isRandomMac(mac)) return null
        return oui[mac.replace(":", "").take(6).uppercase()]
    }
}

class BrandHit(val label: String, val key: String, val source: String)

object Vendors {
    private class Def(val key: String, val label: String, val vendor: String? = null, val name: String? = null, val service: String? = null) {
        val vendorRx = vendor?.let { Regex(it, RegexOption.IGNORE_CASE) }
        val nameRx = name?.let { Regex(it, RegexOption.IGNORE_CASE) }
        val serviceRx = service?.let { Regex(it, RegexOption.IGNORE_CASE) }
    }

    // key = logo key (see BRAND_LOGOS); brands without a logo still get a label and a letter badge
    private val defs = listOf(
        Def("apple", "Apple", "apple", "iphone|ipad|macbook|mac ?mini|imac|apple|airpods|homepod|^mac($|[-_ ])", "_airplay|_companion-link|_raop|_apple-mobdev"),
        Def("samsung", "Samsung", "samsung", "galaxy|samsung|z-?(flip|fold)\\d|(^|[-_ ])s\\d{2}([-_ ]|$)|^sm-[a-z]\\d"),
        Def("google", "Google", "google|nest labs", "fuchsia|chromecast|google|nest|pixel", "_googlecast"),
        Def("amazon", "Amazon", "amazon", "^echo|alexa|amazon|kindle|fire-?tv"),
        Def("sonos", "Sonos", "sonos", "sonos", "_sonos"),
        Def("philipshue", "Philips Hue", "signify|philips lighting", "^hue|philips-?hue", "_hue"),
        Def("synology", "Synology", "synology", "^syno|diskstation|^ds\\d{3}"),
        Def("xiaomi", "Xiaomi", "xiaomi", "xiaomi|^mi[-_]|yeelink|yeelight|roborock|miot|zhimi"),
        Def("playstation", "PlayStation (Sony)", null, "playstation|^ps[345]($|[-_ ])"),
        Def("sony", "Sony", "sony", "bravia|sony"),
        Def("xbox", "Xbox (Microsoft)", null, "xbox"),
        Def("microsoft", "Microsoft", "microsoft", "surface|microsoft"),
        Def("lg", "LG", "lg elec", "^lg|webos|lgwebos"),
        Def("hp", "HP", "hewlett|hp inc", "^hp|laserjet|officejet|deskjet|^npi"),
        Def("epson", "Epson", "epson", "epson"),
        Def("brother", "Brother", "brother", "^brw|brother"),
        Def("canon", "Canon", "canon", "canon"),
        Def("espressif", "Espressif", "espressif", "^esp[-_]?\\d*|espressif", "_esphomelib"),
        Def("raspberrypi", "Raspberry Pi", "raspberry", "raspberry|^pi[-_]"),
        Def("intel", "Intel", "intel"),
        Def("tplink", "TP-Link", "tp-?link", "tp-?link|archer"),
        Def("netgear", "Netgear", "netgear", "netgear"),
        Def("ubiquiti", "Ubiquiti", "ubiquiti", "ubiquiti|unifi"),
        Def("asus", "ASUS", "asus", "asus|^rt-"),
        Def("dell", "Dell", "dell", "^dell"),
        Def("lenovo", "Lenovo", "lenovo", "lenovo|thinkpad"),
        Def("huawei", "Huawei", "huawei", "huawei"),
        Def("nintendo", "Nintendo", "nintendo", "nintendo"),
        Def("nvidia", "NVIDIA", "nvidia", "nvidia|shield"),
        Def("amd", "AMD", "advanced micro"),
        Def("qualcomm", "Qualcomm", "qualcomm"),
        Def("ikea", "IKEA", "ikea", "ikea|tradfri"),
        Def("roku", "Roku", "roku", "roku"),
        Def("tesla", "Tesla", "tesla", "tesla"),
        Def("bose", "Bose", "bose", "bose"),
        Def("panasonic", "Panasonic", "panasonic", "panasonic"),
        Def("siemens", "Siemens", "siemens", "siemens"),
        Def("bosch", "Bosch", "bosch", "bosch"),
        Def("shelly", "Shelly", "allterco|shelly", "^shelly"),
        Def("tado", "tado°", "tado", "^tado"),
        Def("ring", "Ring", null, "^ring[-_ ]"),
        Def("homeassistant", "Home Assistant", null, "homeassistant|^ha[-_]"),
        Def("openwrt", "OpenWrt", null, "openwrt"),
        Def("avm", "AVM", "avm", "^fritz|^avm"),
        Def("eufy", "Eufy (Anker)", "anker", "eufy|anker"),
    )

    /** Order: MAC prefix > name > service/port. [ouiVendor] is the raw vendor of the MAC prefix (null for random MACs). */
    fun detect(d: Device, ouiVendor: String?): BrandHit? {
        if (ouiVendor != null) {
            defs.firstOrNull { it.vendorRx?.containsMatchIn(ouiVendor) == true }?.let { return BrandHit(it.label, it.key, "MAC-Adresse") }
            return BrandHit(shorten(ouiVendor), "", "MAC-Adresse")
        }
        val names = listOf(d.fritzName, d.mdnsName, d.reverseName, d.model, d.customName).filter { it.isNotBlank() }
        defs.firstOrNull { def -> def.nameRx != null && names.any { def.nameRx.containsMatchIn(it) } }?.let { return BrandHit(it.label, it.key, "Name") }
        val services = d.services.joinToString(" ")
        defs.firstOrNull { it.serviceRx?.containsMatchIn(services) == true }?.let { return BrandHit(it.label, it.key, "Dienst") }
        if (62078 in d.ports) return BrandHit("Apple", "apple", "Port 62078")
        return null
    }

    /** "Samsung Electronics Co.,Ltd" → "Samsung Electronics". */
    fun shorten(v: String): String =
        v.replace(Regex("[,.]?\\s*(co\\.?,?\\s*ltd\\.?|ltd\\.?|inc\\.?|corp(oration)?\\.?|gmbh|s\\.?a\\.?|llc|b\\.?v\\.?|ag|limited)\\s*$", RegexOption.IGNORE_CASE), "").trim().trimEnd(',', '.')

    fun annotate(inv: Inventory, oui: Map<String, String>): Inventory =
        inv.copy(devices = inv.devices.map { d ->
            val hit = detect(d, Oui.lookup(oui, d.mac))
            d.copy(vendor = hit?.label.orEmpty(), brandKey = hit?.key.orEmpty(), brandSource = hit?.source.orEmpty())
        })
}
