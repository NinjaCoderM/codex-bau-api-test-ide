# Testplan für die BAU Test-IDE

Der Testplan sichert das Verhalten der IDE vor und nach dem Komponentenumbau. Zuerst wird die Ergebnisansicht aus `EditorComponent` ausgelagert. Die sechs vorhandenen Playwright-Fälle bilden dafür die Ausgangsbasis. Der [fachliche Vertrag](../spec.md) und die [Frontend-Teststrategie](frontend-teststrategie.md) beschreiben die erwarteten Abläufe und die Einrichtung.

## Vorhandene Browserfälle

Alle sechs Fälle sind derzeit in [editor.spec.ts](../tests/e2e/specs/editor.spec.ts) implementiert. Die Zieldateien geben an, wohin sie bei den jeweiligen Auslagerungen gehören.

Am 17. Dezember 2026 bestanden alle sechs Browserfälle in Chromium sowie der HTTP-Smoke-Test.

| Fall | Eingabe oder Ablauf | Erwartetes Ergebnis | Zieldatei |
|---|---|---|---|
| E2E-01 Beispieltests | Die IDE öffnen, **Run** klicken und den Leseschritt im Renderfehler-Fall aufklappen. | Beide Beispieltests zeigen `PASSED`. Im Leseschritt stehen HTTP 500 und `DOCUMENT_RENDER_ERROR`. | `results.spec.ts` |
| E2E-02 DSL-Fehler | Als `ErrorFall` das Feld `internalComment` setzen und die angezeigte Diagnose anklicken. | Die Diagnose nennt das fehlende Schreibrecht. **Run** ist gesperrt. Der Klick fokussiert den Editor. | `diagnostics.spec.ts` |
| E2E-03 Falscher Sollwert | Nach `saveDraft` eine abweichende Beschreibung erwarten und den Test ausführen. | Die Ansicht zeigt Soll- und Istwert. `approve` und `read` erscheinen als `SKIPPED`. | `results.spec.ts` |
| E2E-04 Autovervollständigung | Für `Sachbearbeiter` den Präfix `int` eingeben und `internalComment` übernehmen. | `internalComment=` ersetzt den Präfix. Der Rest des Textes bleibt erhalten. | `editor.spec.ts` |
| E2E-05 Tabwechsel | Zwei Tabs mit verschiedenen Texten anlegen und zwischen ihnen wechseln. | Der gewählte Tab ist als aktiv erkennbar. Die Analyse erhält den jeweiligen Tab-Text. | `workspace.spec.ts` |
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
    editor.spec.ts                  Heute alle sechs Fälle, später Monaco und Completion
    results.spec.ts                 Ziel für die Auslagerung der Ergebnisansicht
    diagnostics.spec.ts             Ziel für die Auslagerung der Diagnosen
    workspace.spec.ts               Ziel für die Auslagerung der Tab- und Projektlogik
scripts/
  smoke.mjs                         HTTP-Smoke-Test für Engine und lokale Dienste
  document-smoke.http               Direkte Prüfung der Dokumentabläufe in IntelliJ
```

- **Testfälle verschieben.** Bei der Auslagerung der Ergebnisansicht wechseln E2E-01 und E2E-03 von `editor.spec.ts` nach `results.spec.ts`. Jeder Fall bleibt genau einmal ausführbar. Die übrigen Fälle wechseln mit ihrem jeweiligen Bedienbereich.
- **Testdaten ablegen.** Kurze DSL-Eingaben und HTTP-Antworten bleiben beim jeweiligen Test. Sobald mehrere Dateien denselben Datensatz benötigen, erhält er eine Datei unter `tests/e2e/fixtures/`. E2E-01 startet die Beispieltests, die die IDE selbst lädt.
- **Laufartefakte ablegen.** Fehler-Traces liegen unter `tests/e2e/test-results/`. Der Ordner ist in Git ignoriert. Testplan, Konfiguration, Specs und gemeinsam genutzte Testdaten werden versioniert. [Ignore-Regeln](../tests/e2e/.gitignore)

## Abnahme je Umbau

1. **Vor der Änderung** bei laufenden Diensten alle sechs Browserfälle ausführen. Der HTTP-Smoke-Test prüft zusätzlich die Engine und die Mock-Dienste.
2. **Nach der Auslagerung** das Frontend neu bauen und dieselben sechs Fälle erneut ausführen. Bei der Ergebnisansicht zählen insbesondere der leere Zustand beim Seitenstart, der Laufstatus und die aufklappbaren HTTP-Details. Eine explizite Prüfung des leeren Zustands ist als Ergänzung für `results.spec.ts` vorgesehen.
3. **Bei einem Fehler** den Trace und die zugehörige HTTP-Antwort prüfen. Die bestehende Verhaltensprüfung bleibt die Referenz für den Umbau. Playwright MCP kann ergänzend den betroffenen Zustand in der laufenden IDE reproduzieren.

Bei laufenden Diensten auf Port 8090 gelten vom Repository-Hauptordner aus diese Befehle. Die einmalige Einrichtung steht in der [Frontend-Teststrategie](frontend-teststrategie.md#suite-ausführen).

```powershell
npm.cmd --prefix tests/e2e test
node scripts/smoke.mjs
```
