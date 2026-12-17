# Testplan für die BAU Test-IDE

Der Testplan sichert das Verhalten der IDE vor und nach dem Komponentenumbau. Zuerst wird die Ergebnisansicht aus `EditorComponent` ausgelagert. Die sechs vorhandenen Playwright-Fälle bilden dafür die Ausgangsbasis. Der [fachliche Vertrag](../spec.md) und die [Frontend-Teststrategie](frontend-teststrategie.md) beschreiben die erwarteten Abläufe und die Einrichtung.

## Vorhandene Browserfälle

Die Fälle sind über `results.spec.ts`, `diagnostics.spec.ts`, `workspace.spec.ts` und `editor.spec.ts` verteilt. Die Zieldateien in der Tabelle zeigen den vorgesehenen Ablageort. [Ergebnisfälle](../tests/e2e/specs/results.spec.ts) · [Diagnosetest](../tests/e2e/specs/diagnostics.spec.ts) · [Tabwechseltest](../tests/e2e/specs/workspace.spec.ts) · [Editorfälle](../tests/e2e/specs/editor.spec.ts)

Am 17. Dezember 2026 bestanden alle sechs Browserfälle in Chromium sowie der HTTP-Smoke-Test.

| Fall | Eingabe oder Ablauf | Erwartetes Ergebnis | Zieldatei |
|---|---|---|---|
| E2E-01 Beispieltests | Die IDE öffnen, **Run** klicken und den Leseschritt im Renderfehler-Fall aufklappen. | Vor dem Start steht „Noch kein Testlauf.“. Danach zeigen beide Beispieltests `PASSED`. Im Leseschritt stehen HTTP 500 und `DOCUMENT_RENDER_ERROR`. | `results.spec.ts` |
| E2E-02 DSL-Fehler | Als `ErrorFall` das Feld `internalComment` setzen, die Diagnose anklicken und die Auswahl durch das erlaubte Feld `description` ersetzen. | Die Diagnose zeigt die Fundstelle und sperrt **Run**. Der Klick markiert den fehlerhaften Parameter im Editor. Nach der Korrektur verschwindet die Diagnose und **Run** ist wieder möglich. | `diagnostics.spec.ts` |
| E2E-03 Falscher Sollwert | Nach `saveDraft` eine abweichende Beschreibung erwarten und den Test ausführen. | Die Ansicht zeigt Soll- und Istwert. `approve` und `read` erscheinen als `SKIPPED`. | `results.spec.ts` |
| E2E-04 Autovervollständigung | Für `Sachbearbeiter` den Präfix `int` eingeben und `internalComment` übernehmen. | `internalComment=` ersetzt den Präfix. Der Rest des Textes bleibt erhalten. | `editor.spec.ts` |
| E2E-05 Tabwechsel | Zwei Tabs mit verschiedenen Texten anlegen und zwischen ihnen wechseln. | Beim Anlegen und Wechsel ist jeweils der gewählte Tab aktiv. Die Analyse erhält den jeweiligen Tab-Text. | `workspace.spec.ts` |
| E2E-06 Projektwechsel | Die Analyse für das erste Projekt zurückhalten, das Projekt wechseln und die alte Antwort freigeben. | Die Diagnose des neuen Projekts bleibt sichtbar. Die alte Diagnose taucht nicht auf. | `workspace.spec.ts` |

Die fachlichen Beispieltests, die Berechtigungsdiagnose, der Sollwertfehler und die Autovervollständigung laufen gegen die lokalen Dienste. Playwright steuert die HTTP-Antworten für die Tab- und Projektwechsel gezielt. So lässt sich insbesondere die Reihenfolge der Analyseanfragen reproduzieren. [Playwright HTTP-Mocks](https://playwright.dev/docs/mock)

## FileStrategy

Mit **FileStrategy** ist hier die Ablage von Testplan, ausführbaren Tests, Testdaten und Laufartefakten im Repository gemeint. Die Dateinamen folgen dem getesteten Bedienbereich.

```text
docs/
  frontend-testplan.md              Testfälle und Abnahmekriterien
  frontend-teststrategie.md         Einrichtung und Ausführung
tests/e2e/
  playwright.config.ts              Browser, Basis-URL und Trace
  specs/
    editor.spec.ts                  Monaco und Projektwechsel
    results.spec.ts                 Ergebnisansicht
    diagnostics.spec.ts             DSL-Fehlerliste und Navigation zur Fundstelle
    workspace.spec.ts               Tabwechsel, vorgesehen für den Projektwechsel
scripts/
  smoke.mjs                         HTTP-Smoke-Test für Engine und lokale Dienste
  document-smoke.http               Direkte Prüfung der Dokumentabläufe in IntelliJ
```

- **Testfälle verschieben.** E2E-01 und E2E-03 liegen bei der Ergebnisansicht, E2E-05 beim Arbeitsbereich und E2E-02 bei den Diagnosen. Jeder Fall ist einmal ausführbar.
- **Testdaten ablegen.** Kurze DSL-Eingaben und HTTP-Antworten bleiben beim jeweiligen Test. Sobald mehrere Dateien denselben Datensatz benötigen, erhält er eine Datei unter `tests/e2e/fixtures/`. E2E-01 startet die Beispieltests, die die IDE selbst lädt.
- **Laufartefakte ablegen.** Fehler-Traces liegen unter `tests/e2e/test-results/`. Der Ordner ist in Git ignoriert. Testplan, Konfiguration, Specs und gemeinsam genutzte Testdaten werden versioniert. [Ignore-Regeln](../tests/e2e/.gitignore)

## Abnahme je Umbau

1. **Vor der Änderung** bei laufenden Diensten alle sechs Browserfälle ausführen. Der HTTP-Smoke-Test prüft zusätzlich die Engine und die Mock-Dienste.
2. **Nach der Auslagerung** das Frontend neu bauen und dieselben sechs Fälle erneut ausführen. `results.spec.ts` prüft den leeren Zustand beim Seitenstart, den Laufstatus und die aufklappbaren HTTP-Details.
3. **Bei einem Fehler** den Trace und die zugehörige HTTP-Antwort prüfen. Die bestehende Verhaltensprüfung bleibt die Referenz für den Umbau. Playwright MCP kann ergänzend den betroffenen Zustand in der laufenden IDE reproduzieren.

Bei laufenden Diensten auf Port 8090 gelten vom Repository-Hauptordner aus diese Befehle. Die einmalige Einrichtung steht in der [Frontend-Teststrategie](frontend-teststrategie.md#suite-ausführen).

```powershell
npm.cmd --prefix tests/e2e test
node scripts/smoke.mjs
```
