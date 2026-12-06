# AndroidNetworkscan

Android-App für ein manuell ausgelöstes Netzwerk-Inventar: liest die Geräteliste der Fritz!Box (TR-064) und ergänzt sie mit eigenen Scans (mDNS, SSDP/UPnP, TCP-Sweep). Nichts läuft im Hintergrund.

Aktuell (0.1.0) ist die App ein **Test**: Er zeigt, was im eigenen Netz auf dem Telefon antwortet, und erzeugt einen kopierbaren Bericht.

## Installation

APK aus dem [neusten Release](https://github.com/rolfwalker71-commits/AndroidNetworkscan/releases/latest) herunterladen und öffnen. Spätere Versionen installiert die App über die Update-Karte selbst.

Voraussetzung: Android 14 oder neuer.

## Fritz!Box einrichten (optional, für das volle Inventar)

1. Heimnetz → Netzwerk → Netzwerkeinstellungen → «Zugriff für Anwendungen zulassen».
2. System → Fritz!Box-Benutzer: eigenen Benutzer mit minimalen Rechten anlegen.
3. Benutzer und Passwort in der App eintragen. Das Passwort wird verschlüsselt auf dem Gerät gespeichert.

## Bauen

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
sh scripts/build-apk.sh
```
