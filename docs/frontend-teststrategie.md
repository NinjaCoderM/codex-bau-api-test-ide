# Projektstruktur und Playwright-Testbasis

## Entscheidung

Für die BAU Test-IDE empfehle ich **ein gemeinsames Git-Repository mit drei getrennt ausführbaren Projekten**. Das Frontend bleibt eine Angular-Anwendung, das Backend ein Maven-Projekt und die Playwright-Suite erhält ein kleines eigenes Projekt unter `tests/e2e/`. Die Suite kann das gebaute Frontend im Browser sowohl mit kontrollierten HTTP-Antworten als auch mit dem lokalen Backend prüfen. Alle drei Projekte stehen im selben Commit, sodass Änderungen am HTTP-Vertrag und an den zugehörigen Prüfungen zusammen versioniert werden können.

```text
frontend/           Angular und Monaco
backend/            Kotlin, Spring Boot und lokale Mock-Dienste
tests/
  e2e/              Playwright-Tests für die IDE als Anwendung
    package.json
    package-lock.json
    playwright.config.ts
    specs/
scripts/            Start, Stopp und die bestehenden HTTP-Prüfungen
```

Die Playwright-Suite liegt unter `tests/e2e/`. Die Ergebnisansicht liegt unter `frontend/src/ide/results/`. `TestResultComponent` erhält das Testergebnis vom Editor und verwendet `ActionResultComponent` für den Ergebnisbaum. `EditorTabsComponent` zeigt die Tabs an und meldet das Auswählen oder Anlegen eines Tabs an den Editor. `DiagnosticsComponent` zeigt DSL-Fehler mit Zeile und Spalte und meldet die gewählte Fundstelle. Als weitere Aufteilung sind Monaco und der Arbeitsbereich vorgesehen. Monaco besitzt dann die Editor-Instanz und die Textmodelle. Der Arbeitsbereich verwaltet Tab, Projekt, laufende Anfragen und Ergebnisse. [TestResultComponent](../frontend/src/ide/results/test-result.component.ts) · [ActionResultComponent](../frontend/src/ide/results/action-result.component.ts) · [EditorTabsComponent](../frontend/src/ide/tabs/editor-tabs.component.ts) · [DiagnosticsComponent](../frontend/src/ide/diagnostics/diagnostics.component.ts)

## Was heute schon vorhanden ist

| Quelle | Was sie festhält |
|---|---|
| [`spec.md`](../spec.md) | Beschreibt das erwartete Verhalten und enthält die beiden ausführbaren DSL-Beispiele. |
| [`scripts/smoke.mjs`](../scripts/smoke.mjs) | Prüft die HTTP-Antworten der Engine und der Mock-Dienste, darunter beide DSL-Läufe, Rollenrechte, DSL-Fehler, Abbruch und Autovervollständigung. |
| [`scripts/document-smoke.http`](../scripts/document-smoke.http) | Prüft die beiden Baudokument-Szenarien direkt im IntelliJ HTTP Client, einschließlich Weitergabe der Dokument-ID, HTTP 403 und erwartetem HTTP 500. |
| `.runtime/browser-test.cjs` | Enthält bereits einen lokalen Playwright-Check für Monaco, die Beispieltests, die HTTP-Details, Diagnosen und Autovervollständigung. `.runtime/` wird von Git ignoriert. |

Die Browserfälle greifen die Abläufe aus dem lokalen Browsercheck auf und ergänzen Prüfungen für den Tab- und Projektwechsel. Die Ergebnisfälle liegen in `results.spec.ts`, der Tabwechsel in `workspace.spec.ts` und der DSL-Fehlerfall in `diagnostics.spec.ts`. [Editor-Tests](../tests/e2e/specs/editor.spec.ts) · [Ergebnistests](../tests/e2e/specs/results.spec.ts) · [Tabwechseltest](../tests/e2e/specs/workspace.spec.ts) · [Diagnosetest](../tests/e2e/specs/diagnostics.spec.ts)

## Wie wir das Verhalten vor dem Umbau festhalten

Als Ausgangsbasis dienen konkrete Prüfungen mit sichtbaren Erwartungen. Die beiden DSL-Beispiele aus `spec.md` liefern dafür die fachlichen Szenarien.

| Browserfall | Erwartetes Verhalten |
|---|---|
| Beispieltests ausführen | Nach Klick auf **Run** erscheinen beide Beispieltests als bestanden. In den aufklappbaren Details des Renderfehler-Falls stehen HTTP 500 und `DOCUMENT_RENDER_ERROR`. |
| DSL-Fehler anzeigen | Eine unerlaubte Angabe von `internalComment` erzeugt eine Diagnose. **Run** ist deaktiviert. Ein Klick auf die Meldung markiert den fehlerhaften Parameter. Nach der Korrektur wird **Run** wieder aktiviert. |
| Fehlgeschlagene Erwartung anzeigen | Ein absichtlich falscher Sollwert erzeugt eine Meldung mit Soll- und Istwert. Abhängige Aktionen erscheinen als `SKIPPED`. |
| Tab und Projekt wechseln | Tabs behalten ihren jeweiligen Text. Eine verspätete Analyse des vorigen Projekts überschreibt die aktuellen Diagnosen nicht. |
| Autovervollständigung einsetzen | Ein Vorschlag lässt sich in Monaco übernehmen und ersetzt den getippten Präfix. |

Für die Beispieltests nutzt die Suite die lokalen Dienste. Den Projektwechsel prüft Playwright mit kontrollierten Antworten für `/api/projects` und `/api/analyze`. Dadurch kann der Test gezielt bestimmen, wann die alte Antwort freigegeben wird. Die Prüfungen orientieren sich an der sichtbaren Oberfläche, etwa am **Run**-Button, an der Fehlerliste und am Ergebnisbaum. [Playwright HTTP-Mocks](https://playwright.dev/docs/mock) · [Playwright Best Practices](https://playwright.dev/docs/best-practices#test-user-visible-behavior)

## Suite ausführen

Installiere die Testabhängigkeiten und Chromium einmal aus dem Repository-Hauptordner.

```powershell
npm.cmd --prefix tests/e2e ci
npm.cmd --prefix tests/e2e exec -- playwright install --only-shell chromium
```

Starte die lokalen Dienste, falls die IDE auf Port 8090 noch nicht läuft. Füge `-Build` an das Startskript an, wenn du geänderten Anwendungscode vor dem Test neu bauen möchtest.

```powershell
powershell.exe -ExecutionPolicy Bypass -File .\scripts\start.ps1
npm.cmd --prefix tests/e2e test
```

Bei Fehlern speichert Playwright einen Trace unter `tests/e2e/test-results/`. Der ergänzende HTTP-Smoke-Test lässt sich bei laufenden Diensten mit `node scripts/smoke.mjs` ausführen. Nach jeder Auslagerung im Frontend lässt sich dieselbe Browser-Suite erneut ausführen.

Die Ausgangsbasis wurde am 16. Dezember 2026 bestätigt. Alle sechs Browserfälle bestanden in zwei Durchläufen mit Chromium, und der HTTP-Smoke-Test war erfolgreich.
