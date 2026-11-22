---
name: monaco-editor
description: Monaco Editor in Webanwendungen integrieren, konfigurieren und Fehler bei Loadern, Workern, Models, Layout, Events und Lebenszyklen beheben. Fuer reine Tokenisierung oder Autovervollstaendigung die jeweils spezialisierten Monaco-Skills bevorzugen.
---

# Monaco Editor

Arbeite im vorhandenen Framework und Buildsystem. Ermittle zuerst die installierte Monaco-Version, den Ladeweg (AMD oder ESM), Model-Erzeugung und Besitzer der Editor-Instanz. Pruefe bei API-Fragen die Typdefinitionen der installierten Version; aktuelle Online-Dokumentation kann davon abweichen. Fuehre keine Loader-Migration oder Versionsanhebung ohne Bezug zur Aufgabe durch.

## Integration und Fehlersuche

- Unterscheide Editor-Instanz, Textmodel und globale Sprachregistrierungen. Registriere Provider pro beabsichtigtem Sprach-/Anwendungskontext und verhindere doppelte Registrierung beim erneuten Mounten.
- Gib jedem Dokument bei mehreren Dateien eine stabile, passende Model-URI. Erhalte Undo-Verlauf und View-State beim Model-Wechsel, wenn die Anwendung dies braucht; vermeide unnoetiges `setValue` bei jedem Rendern.
- Klaere die Besitzverhaeltnisse: Editor, selbst erzeugte Models, Listener, Provider und Observer muessen beim Ende ihres jeweiligen Lebenszyklus freigegeben werden. Gemeinsam genutzte Models oder Provider nicht beim Schliessen eines einzelnen Editors zerstoeren.
- Bei leerem Editor oder falscher Groesse zuerst Container-Abmessungen und Sichtbarkeit pruefen. `automaticLayout` beziehungsweise gezieltes `layout()` an tatsaechliche Containerwechsel anpassen.
- Bei Worker-/Loaderfehlern Netzwerkpfade, Build-Assets, CSP und Deployment-Unterpfade pruefen. Worker-Konfiguration auf den bestehenden AMD-/ESM-Ladeweg abstimmen; keine zwei Monaco-Laufzeiten mischen.
- Marker ueber einen stabilen Owner setzen und nach neuer Analyse beziehungsweise Dokumentwechsel aktualisieren. Veraltete asynchrone Analysen anhand von Model-Identitaet und Version verwerfen.
- Monaco-Positionen sind 1-basiert; Spalten beruhen auf UTF-16-Codeeinheiten. Offsets anderer Backends an der API-Grenze ausdruecklich umrechnen.

## Projekthinweise

Wenn das aktuelle Repository `poc-bau-api-test-ide` ist, vor Aenderungen die Hinweise am Code bestaetigen:

- `frontend/src/main.ts`: Angular-Startpunkt zur Editor-Komponente, AMD-Lader ueber `window.require`, Sprache `bau-dsl`, Theme `bau-lab`, Editor und Provider.
- `frontend/src/index.html` sowie Build-Konfiguration: Loader und `/vs`-Assets.
- `frontend/package.json`: installierte Version und verfuegbare Build-/E2E-Befehle.
- `Engine-Controller im Kotlin-Backend`: `/api/analyze`, `/api/complete`, `/api/run`.

## Pruefung

Waehle die Pruefung nach dem Eingriff: Frontend-Build fuer Typ-/Integrationsaenderungen; Browserpruefung fuer Layout, Worker und Bedienung. Bei Lebenszyklus-Aenderungen mehrfach oeffnen/schliessen und gegebenenfalls zwei Editor-Instanzen pruefen. Berichte beobachtetes Verhalten und noch nicht ausgefuehrte Pruefungen.

API-Einstieg bei Bedarf: [offizielle Monaco-Dokumentation](https://microsoft.github.io/monaco-editor/typedoc/). Fuer ausschliessliche Highlighting- oder Completion-Aufgaben die passenden spezialisierten Skills verwenden, sofern verfuegbar; sie sind keine Voraussetzung fuer diesen Skill.
