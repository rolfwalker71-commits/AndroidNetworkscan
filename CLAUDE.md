# CLAUDE.md

AndroidNetworkscan («Netzwerkscan») ist eine native Android-App (Kotlin, Jetpack Compose, Material 3, minSdk 34, compileSdk 37.1, targetSdk 36): ein manuell ausgelöstes Netzwerk-Inventar. Scan per Knopfdruck, nichts läuft im Hintergrund. Repo `rolfwalker71-commits/AndroidNetworkscan`. Aufbau und Update-Mechanismus analog `../AndroidSysinfo`.

## Idee

Android liefert ohne Root keine MAC-Adressen anderer Geräte (ARP-Tabelle gesperrt seit Android 10). Darum zwei Quellen, die über die IP zusammengeführt werden:

1. **Fritz!Box per TR-064** (HTTPS 49443, Digest-Login): Hostliste mit IP, MAC, Name, Verbindungsart, Datenrate; Mesh-Topologie; WAN- und WLAN-Infos. Das ist das eigentliche Inventar.
2. **Eigene Scans** (mDNS, SSDP/UPnP, TCP-Sweep, Reverse-DNS): Dienste, Modelle, offene Ports, Geräte, die der Router nicht kennt.

Spätere Ausbaustufen: Room-Inventar mit eigenen Namen und «zuerst/zuletzt gesehen», Vergleich mit dem letzten Scan (neu/weg), Topologie-Grafik (Mesh-Baum), Hersteller über die IEEE-OUI-Liste (offline), Wake-on-LAN, CSV-Export.

## Stand

**Version 0.2.0 ist die eigentliche App** (Tabs Geräte / Topologie / Einstellungen). Der Probe lebt als «Einstellungen & Diagnose» weiter (Fritz!Box-Zugang, Schritt-für-Schritt-Tests, Bericht). Aufbau 0.2:
- `inventory/`: `Model.kt` (Device, FritzHost, Mesh, Inventory; Schlüssel = MAC, rein per Scan gefundene Geräte `ip:<adresse>`), `Merge.kt` (Router-Liste + Scans zusammenführen, neu/weg/wieder da; beim ersten Scan nichts «neu»), `Store.kt` (eine JSON-Datei `inventory.json` in `filesDir`, bewusst kein Room: ~100 Geräte, kein KSP-Risiko mit AGP 9), `ScanEngine.kt` (Fritz!Box → Sweep → mDNS nacheinander), `Wol.kt` (Wake-on-LAN nur auf Tipp).
- `AppModel` (ViewModel) hält Inventar, Router-Login und laufenden Scan. `ui/`: Geräteliste mit Filtern (Aktiv / Neu/Weg / Offline / Alle), Suche, Detail-Sheet (eigener Name, Notiz, Aufwecken, Entfernen), Mesh-Baum (BFS vom Master, einklappbar), CSV-Teilen als Text.
- Namen: eigener Name > Router-Name > mDNS > Reverse-DNS. Offline-Altlasten mit Zufalls-MAC (Bit 0x02) sind standardmässig ausgeblendet.
- WAN-Einheit: bei Fiber/Ethernet liefert die Fritz!Box `NewLayer1*MaxBitRate` in kbit/s (roh 1000000 = 1 Gbit/s), bei DSL in bit/s (`wanMbit`).
- Unit-Tests für `Merge` unter `app/src/test`. Release-Build (R8) im Emulator geprüft: Inventar wird geladen und gespeichert.
- 0.3.0: Hersteller/Marke (`inventory/Vendors.kt`): MAC-Präfix (IEEE-OUI, optional `assets/oui.tsv`, erzeugt mit `scripts/oui-asset.py`; die IEEE lehnt skriptgesteuerte Downloads ab, `oui.csv` im Browser laden) > Name > Dienst/Port. Logos aus Simple Icons (CC0-Dateien, Marken gehören den Herstellern) in Markenfarben (`BrandLogos.kt`, Vektoren `drawable/brand_*.xml`), Buchstaben-Kreis ohne Logo. Illustrierte Infokarten (Higgsfield) in `drawable-nodpi`, Update-Karte auch auf dem Geräte-Tab.
- Marken-Logos: Originale (mehrfarbig, WebP) in `res/drawable-nodpi/brandc_*.webp`, Quellen und Lizenzen siehe `docs/brand-logo-sources.md`; wo es keins gibt, bleibt der einfarbige Vektor `brand_*.xml`. Dunkle Logos liegen im Dark Mode auf heller Kachel. Marken gehören den Herstellern.
- Noch offen: Topologie als echte Grafik statt Baumliste, CSV als Datei statt Text.
- 0.4.0: **Tab «Tools»** mit 16 Werkzeugen (`ui/tools/`, Logik in `tools/`): Ping (live), Traceroute (`ping -t <ttl>`), Port-Scanner (Radar), Latenz-Monitor, DNS (eigener Wire-Parser `DnsWire`), WHOIS/RDAP (rdap.org; .ch/.li/.de/.io/.uk direkt bei der Registry, weil rdap.org sie nicht kennt), Öffentliche IP (IPv4 + IPv6 über ipify, Anbieter über ipwho.is), Speedtest (Cloudflare), WLAN-Analyse (Android 16/17 liefert die Liste nur mit `ACCESS_FINE_LOCATION` plus Standortdiensten, nicht allein mit `NEARBY_WIFI_DEVICES`), Signal-Messgerät, TLS-Zertifikat, HTTP-Check, Fritz!Box-Live-Datenrate (TR-064, Differenz der Byte-Zähler; `GetAddonInfos` fehlt auf der Fiber-Box), Wake-on-LAN (Favoriten), Subnetz-Rechner, Hersteller-Suche. Apps können kein rohes ICMP: Ping läuft über `/system/bin/ping`, Fallback TCP-Connect. Grafiken (`ui/Charts.kt`: LineChart, Gauge, Radar, SparkLine) per Compose-Canvas. Infokarten (Higgsfield, ozeantürkis, `drawable-nodpi/tools_*.webp`).
- 0.4.0: **Standorte** (`inventory/Places.kt`, `ui/PlaceBar.kt`): pro Ort ein eigenes Inventar (`inventory.json` für «home», sonst `inventory-<id>.json`), Fingerabdruck «Netz/Präfix|Gateway», Hinweis bei unbekanntem Netz, Standort lernt das Netz beim manuellen Wechsel; pro Ort Schalter «Fritz!Box abfragen» (aus = nur Sweep + mDNS, keine MACs). Offen: Texte der Scan-Karte und der Topologie erwähnen die Fritz!Box auch an Orten ohne Router.
- 0.4.0: **Widgets** (`widget/Widgets.kt`): Latenz (Router + 1.1.1.1) und Wake-on-LAN (bis 3 Favoriten); `updatePeriodMillis=0`, gemessen wird nur auf Tipp.
- 0.4.0: **Länderflaggen** (`tools/Geo.kt`): ipwho.is liefert das Land öffentlicher Adressen (private nie), per Schalter in der Tools-Übersicht abschaltbar. Bei Anycast (1.1.1.1) ist es das Registrierungsland.
- 0.4.0: `assets/oui.tsv` ist da (40 347 Hersteller aus Wiresharks `manuf`, `scripts/oui-from-manuf.py`; die IEEE-Quelle lehnt Skripte ab).
- 13.12.2026: **Umbau auf Material You** (`ui/Theme.kt`, `ui/Kit.kt`, `ui/Icons.kt`): keine TopAppBar, grosse Titel, Standort als Knopf, segmentierte Listen, «Scannen» als Knopf unten rechts, alle 16 Tools auf einer Seite, Diagnose als Unterseite der Einstellungen, Länderflaggen-Schalter dort. Grafiken im flachen Linienstil (Stil C); Bilder der Tool-Gruppen entfernt.
- Im Emulator erscheinen die NAT-Adressen 10.0.2.x als Geräte «ohne MAC»: Eigenheit des Emulators, nicht des Codes.

Version 0.1.0 war ein **Probe** (wie «Bluetooth-Test» in Sysinfo): Er zeigt, was im echten Netz auf dem Zielgerät (Galaxy S25+, Android 17) antwortet, und liefert einen kopierbaren Bericht inkl. Auswertung «was sehen die Scans von dem, was die Fritz!Box kennt». Nach dem Bericht entschieden wir über den Umfang der eigentlichen App.

Offene Annahmen, die der Probe klären soll:
- Liefern `X_AVM-DE_GetHostListPath` und `X_AVM-DE_GetMeshListPath` auf dieser FRITZ!OS-Version Daten, und über welchen Port (49443 oder 443) sind sie erreichbar?
- Ist `/proc/net/arp` bzw. `ip neigh` auf Android 17 wirklich gesperrt?
- Blockiert Android 17 Zugriffe aufs lokale Netz (Berechtigung `ACCESS_LOCAL_NETWORK`, Name noch nicht gegen die Doku geprüft; bei targetSdk < 37 nicht erzwungen)?
- Wie viele Geräte sehen mDNS, SSDP und der Sweep im Vergleich zur Hostliste der Fritz!Box?

## Befunde aus dem Probe

Samsung S25+ (SM-S938B), Android 17 (API 37), 06.12.2026, App targetSdk 36:
- **Android 17 sperrt das lokale Netz auch bei targetSdk 36.** TCP zu LAN-Hosts läuft in einen Timeout, UDP/Multicast gibt `EPERM`, `NsdManager` meldet Code 7 (`FAILURE_PERMISSION_DENIED`). Nur DNS zum Router (Port 53) geht durch, deshalb sah der Sweep nur das Gateway. Die Doku verspricht für targetSdk < 37 einen impliziten Grant bei `INTERNET`; das stimmt hier nicht. Ob die Ursache die ausdrückliche Deklaration von `ACCESS_LOCAL_NETWORK` im Manifest oder One UI 9 ist, ist offen. Seit 0.1.1 fragt die App die Berechtigung zur Laufzeit an und warnt in jedem Schritt, wenn sie fehlt.
- `/proc/net/arp` und `ip neigh` sind gesperrt (auch im Emulator, API 36): MAC-Adressen gibt es nur über die Fritz!Box.

**Mit erteilter Berechtigung läuft auf dem S25+ alles durch** (0.1.2, 06.12.2026 21:15): Fritz!Box-Login, Hostliste (99 Einträge, 29 aktiv), Mesh-Liste (40 Knoten), mDNS (28 Dienste, 11 Geräte), SSDP (2 Geräte), Sweep (24 Geräte in 5,7 s). Die Scans sehen zusammen 23 der 29 aktiven Fritz!Box-Geräte (das eigene Telefon wird nicht gescannt) und finden ein Gerät, das die Fritz!Box als inaktiv führt (192.168.5.124 mit offenen Ports): Die Hostliste kann veraltet sein. Der Sweep ist die stärkste Scan-Quelle (Ports, Reverse-DNS über die Fritz!Box); mDNS liefert Gerätetyp und Modell (Apple TV, Nest Hub, HomeKit, Matter, SMB); SSDP antwortet nur von Router und NAS (103 Antworten von 2 Geräten) und ist fast nutzlos. Reverse-DNS kann falsche Namen liefern (.88 löst als MacMiniM4 auf, die Fritz!Box nennt es «Mac»): Namen aus der Hostliste haben Vorrang.
Der Absturz auf dem S25+ bei mDNS (0.1.1, vermutlich im Pfad ohne Berechtigung) ist nicht reproduziert und nicht als Ursache bestätigt; 0.1.2 hat gehärtete NSD-Callbacks und `CrashLog`.
WAN-Einheit: war in 0.1.2 falsch («1 Mbit»), in 0.2.0 behoben (siehe oben).

Fritz!Box 5530 Fiber, FRITZ!OS 257.08.25 (zuerst im Emulator getestet, Zugriff über die NAT des Macs):
- TR-064 über HTTPS 49443 funktioniert mit Digest-Login, 31 Dienste inkl. `X_AVM-DE_*`. `tr64desc.xml` ist ohne Login lesbar; `Hosts:GetHostNumberOfEntries` ebenfalls, alles andere braucht den Login (sonst 401).
- Hostliste: `X_AVM-DE_GetHostListPath` → `/devicehostlist.lua?sid=…`, erreichbar auf Port 49443. Felder: Index, IPAddress, MACAddress, Active, HostName, InterfaceType, X_AVM-DE_Port/Speed/Model/DeviceClass/FriendlyName/Guest/WANAccess/IsMeshable … 99 Einträge, davon 29 aktiv.
- Hostliste ist **nicht eindeutig nach IP** (192.168.5.101 kommt zweimal vor, einmal aktiv, einmal inaktiv) und enthält viele inaktive Altlasten mit zufälligen MACs (`PC-xx-xx-…`, Privacy-MACs). Das Inventar muss nach MAC schlüsseln, inaktive und zufällige MACs (Bit 0x02 im ersten Oktett) gesondert behandeln.
- Mesh-Liste: `X_AVM-DE_GetMeshListPath`, JSON, Schema 8.7, 42 Knoten; der Master (`mesh_role` master) hat 29 Links, Clients haben Rolle `unknown`. Reicht für eine echte Baum-Grafik.
- Die Scans (mDNS, SSDP) sehen nur einen Teil der aktiven Geräte (im Emulator 13 von 29): Die Fritz!Box ist die Hauptquelle, die Scans liefern Dienste und Modelle dazu.

## Befehle

Unter Windows (Git Bash) findet `scripts/build-apk.sh` das JDK von Android Studio selbst, das SDK liegt unter `C:/Users/rolf/Android/Sdk`. Auf dem Mac: Gradle ohne Android Studio. Java 21 (Temurin), Android-SDK unter `~/Library/Android/sdk` (`local.properties`).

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
- Signierung: `networkscan-release.jks` + `keystore.properties` lokal, in `.gitignore`. Eigener Schlüssel, nicht der von Sysinfo. Er darf nie ersetzt werden, sonst lassen sich bestehende Installationen nicht mehr aktualisieren. Sicherungskopie ausserhalb des Repos anlegen. **Seit 0.5.0 (13.12.2026) neuer Schlüssel** unter `C:\Users\rolf\Android\keys\networkscan\` (auf dem PC war der alte vom Mac nicht da): Installationen bis 0.4.1 müssen einmal deinstalliert werden. Gebaut wird jetzt auf dem PC.
- Router-Passwort nur verschlüsselt im Android Keystore (`SecretStore`), nie im Bericht, nie in Logs. Das Router-Zertifikat wird per Trust-on-first-use gepinnt (`TofuTrust`), Logins laufen nur über HTTPS. Klartext-HTTP ist nur für UPnP-Beschreibungen im LAN erlaubt (`usesCleartextTraffic`), und es werden nur Beschreibungs-URLs verfolgt, die auf die antwortende IP zeigen.
- Der Bericht kürzt MAC-Adressen standardmässig (`aa:bb:cc:xx:xx:xx`); die externe IPv4 der Fritz!Box wird nur klassifiziert (öffentlich/CGNAT/privat), nicht ausgegeben.
- Alles ist nur lesend: kein Schreiben auf Router oder Geräte (Wake-on-LAN käme später, nur auf ausdrückliche Aktion).
- Code-Kommentare und Commit-Messages Englisch.
