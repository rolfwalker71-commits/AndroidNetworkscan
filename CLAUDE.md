# CLAUDE.md

AndroidNetworkscan («Netzwerkscan») ist eine native Android-App (Kotlin, Jetpack Compose, Material 3, minSdk 34, compileSdk 37.1, targetSdk 36): ein manuell ausgelöstes Netzwerk-Inventar. Scan per Knopfdruck, nichts läuft im Hintergrund. Repo `rolfwalker71-commits/AndroidNetworkscan`. Aufbau und Update-Mechanismus analog `../AndroidSysinfo`.

## Idee

Android liefert ohne Root keine MAC-Adressen anderer Geräte (ARP-Tabelle gesperrt seit Android 10). Darum zwei Quellen, die über die IP zusammengeführt werden:

1. **Fritz!Box per TR-064** (HTTPS 49443, Digest-Login): Hostliste mit IP, MAC, Name, Verbindungsart, Datenrate; Mesh-Topologie; WAN- und WLAN-Infos. Das ist das eigentliche Inventar.
2. **Eigene Scans** (mDNS, SSDP/UPnP, TCP-Sweep, Reverse-DNS): Dienste, Modelle, offene Ports, Geräte, die der Router nicht kennt.

Spätere Ausbaustufen: Room-Inventar mit eigenen Namen und «zuerst/zuletzt gesehen», Vergleich mit dem letzten Scan (neu/weg), Topologie-Grafik (Mesh-Baum), Hersteller über die IEEE-OUI-Liste (offline), Wake-on-LAN, CSV-Export.

## Stand

Version 0.1.0 ist ein **Probe** (wie «Bluetooth-Test» in Sysinfo): Er zeigt, was im echten Netz auf dem Zielgerät (Galaxy S25+, Android 17) antwortet, und liefert einen kopierbaren Bericht inkl. Auswertung «was sehen die Scans von dem, was die Fritz!Box kennt». Nach dem Bericht entscheiden wir über den Umfang der eigentlichen App.

Offene Annahmen, die der Probe klären soll:
- Liefern `X_AVM-DE_GetHostListPath` und `X_AVM-DE_GetMeshListPath` auf dieser FRITZ!OS-Version Daten, und über welchen Port (49443 oder 443) sind sie erreichbar?
- Ist `/proc/net/arp` bzw. `ip neigh` auf Android 17 wirklich gesperrt?
- Blockiert Android 17 Zugriffe aufs lokale Netz (Berechtigung `ACCESS_LOCAL_NETWORK`, Name noch nicht gegen die Doku geprüft; bei targetSdk < 37 nicht erzwungen)?
- Wie viele Geräte sehen mDNS, SSDP und der Sweep im Vergleich zur Hostliste der Fritz!Box?

## Befunde aus dem Probe

Samsung S25+ (SM-S938B), Android 17 (API 37), 06.12.2026, App targetSdk 36:
- **Android 17 sperrt das lokale Netz auch bei targetSdk 36.** TCP zu LAN-Hosts läuft in einen Timeout, UDP/Multicast gibt `EPERM`, `NsdManager` meldet Code 7 (`FAILURE_PERMISSION_DENIED`). Nur DNS zum Router (Port 53) geht durch, deshalb sah der Sweep nur das Gateway. Die Doku verspricht für targetSdk < 37 einen impliziten Grant bei `INTERNET`; das stimmt hier nicht. Ob die Ursache die ausdrückliche Deklaration von `ACCESS_LOCAL_NETWORK` im Manifest oder One UI 9 ist, ist offen. Seit 0.1.1 fragt die App die Berechtigung zur Laufzeit an und warnt in jedem Schritt, wenn sie fehlt.
- `/proc/net/arp` und `ip neigh` sind gesperrt (auch im Emulator, API 36): MAC-Adressen gibt es nur über die Fritz!Box.

Fritz!Box 5530 Fiber, FRITZ!OS 257.08.25 (im Emulator getestet, Zugriff über die NAT des Macs):
- TR-064 über HTTPS 49443 funktioniert mit Digest-Login, 31 Dienste inkl. `X_AVM-DE_*`. `tr64desc.xml` ist ohne Login lesbar; `Hosts:GetHostNumberOfEntries` ebenfalls, alles andere braucht den Login (sonst 401).
- Hostliste: `X_AVM-DE_GetHostListPath` → `/devicehostlist.lua?sid=…`, erreichbar auf Port 49443. Felder: Index, IPAddress, MACAddress, Active, HostName, InterfaceType, X_AVM-DE_Port/Speed/Model/DeviceClass/FriendlyName/Guest/WANAccess/IsMeshable … 99 Einträge, davon 29 aktiv.
- Hostliste ist **nicht eindeutig nach IP** (192.168.5.101 kommt zweimal vor, einmal aktiv, einmal inaktiv) und enthält viele inaktive Altlasten mit zufälligen MACs (`PC-xx-xx-…`, Privacy-MACs). Das Inventar muss nach MAC schlüsseln, inaktive und zufällige MACs (Bit 0x02 im ersten Oktett) gesondert behandeln.
- Mesh-Liste: `X_AVM-DE_GetMeshListPath`, JSON, Schema 8.7, 42 Knoten; der Master (`mesh_role` master) hat 29 Links, Clients haben Rolle `unknown`. Reicht für eine echte Baum-Grafik.
- Die Scans (mDNS, SSDP) sehen nur einen Teil der aktiven Geräte (im Emulator 13 von 29): Die Fritz!Box ist die Hauptquelle, die Scans liefern Dienste und Modelle dazu.

## Befehle

Gradle ohne Android Studio. Java 21 (Temurin), Android-SDK unter `~/Library/Android/sdk` (`local.properties`).

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./gradlew assembleDebug                          # Debug-APK
sh scripts/build-apk.sh 2026120602               # signierte Release-APK nach apk/Netzwerkscan-<Version>-<Build>.apk
sh scripts/release.sh 2026120602 "Was ist neu"   # bauen, committen, taggen, pushen, GitHub-Release mit APK + icon.png
```

## Konventionen

- UI-Sprache Deutsch (Schweizer Schreibweise, nie «ß»). Datum `dd.MM.yyyy`, Zeit `HH:mm`, Zahlen de-CH.
- `versionCode` = `yyyymmddNN` in `app/build.gradle.kts`. APK-Asset `Netzwerkscan-<Version>-<versionCode>.apk` (die App liest den versionCode daraus), dazu `icon.png` am Release.
- Update-Mechanismus über GitHub-Releases (`update/`, PackageInstaller); Repo muss öffentlich bleiben.
- Signierung: `networkscan-release.jks` + `keystore.properties` lokal, in `.gitignore`. Eigener Schlüssel, nicht der von Sysinfo. Er darf nie ersetzt werden, sonst lassen sich bestehende Installationen nicht mehr aktualisieren. Sicherungskopie ausserhalb des Repos anlegen.
- Router-Passwort nur verschlüsselt im Android Keystore (`SecretStore`), nie im Bericht, nie in Logs. Das Router-Zertifikat wird per Trust-on-first-use gepinnt (`TofuTrust`), Logins laufen nur über HTTPS. Klartext-HTTP ist nur für UPnP-Beschreibungen im LAN erlaubt (`usesCleartextTraffic`), und es werden nur Beschreibungs-URLs verfolgt, die auf die antwortende IP zeigen.
- Der Bericht kürzt MAC-Adressen standardmässig (`aa:bb:cc:xx:xx:xx`); die externe IPv4 der Fritz!Box wird nur klassifiziert (öffentlich/CGNAT/privat), nicht ausgegeben.
- Alles ist nur lesend: kein Schreiben auf Router oder Geräte (Wake-on-LAN käme später, nur auf ausdrückliche Aktion).
- Code-Kommentare und Commit-Messages Englisch.
