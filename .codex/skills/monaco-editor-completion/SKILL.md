---
name: monaco-editor-completion
description: Monaco Editor Autovervollstaendigung implementieren und debuggen, mit registerCompletionItemProvider, kontextbezogenen Vorschlaegen, Ersetzungsbereichen, Snippets und Backend-Endpunkten wie /api/complete. Verwenden bei IntelliSense-, Suggest- oder complete-Anfragen fuer Monaco.
---

# Monaco Editor Completion

Verfolge die gesamte Kette vom Cursor ueber Provider und optionales Backend bis zum eingefuegten Text. Lies den Request-/Response-Vertrag beider Seiten, bevor du Vorschlaege oder Ranges aenderst. Nutze die Typdefinitionen der installierten Monaco-Version.

## Provider und Einfuegeverhalten

- `registerCompletionItemProvider` fuer die richtige Language-ID registrieren und sein Disposable dem passenden Lebenszyklus zuordnen. Globale Provider duerfen beim erneuten Mounten keine doppelten Vorschlaege erzeugen.
- `provideCompletionItems(model, position, context, token)` mit dem uebergebenen Model auswerten, nicht mit einer eventuell anderen globalen Editor-Instanz. Manuelles Ausloesen und passende `triggerCharacters` unterstuetzen; Quick-Suggest-Einstellungen in Strings/Kommentaren separat pruefen.
- `label` ist Anzeigetext; `insertText` ist der einzufuegende Text. Art, Details, Filter- und Sortiertext nach fachlichem Bedarf setzen. Fuer Platzhalter-Snippets `InsertAsSnippet` bewusst aktivieren und literale Dollarzeichen/Backslashes korrekt behandeln.
- Die Range bestimmt den tatsaechlich ersetzten Text. Fuer einfache Bezeichner `getWordUntilPosition` als Ausgangspunkt nutzen; bei Pfaden, Bindestrichen, Quotes, Parametern und `${...}` den sprachspezifischen Bereich berechnen. Vorhandene Zeichen rechts vom Cursor, Einrueckung und Trennzeichen beruecksichtigen.
- Zeilen und Spalten sind 1-basiert, Endspalten exklusiv; Spalten verwenden UTF-16-Codeeinheiten. API-Offsets und nullbasierte Indizes an der Grenze konvertieren. Insert-/Replace-Ranges nur verwenden, wenn die installierte API sie unterstuetzt und das gewuenschte Verhalten sie benoetigt.

## Asynchrones Backend

- Dokumentumfang bewusst festlegen: Praefix bis zum Cursor reicht fuer manche Grammatiken; andere brauchen den gesamten Quelltext plus Cursorposition. Den Vertrag nicht einseitig aendern.
- Monaco-Cancellation an einen eigenen `AbortController` pro Request anbinden, sofern der HTTP-Helfer dies erlaubt; Listener danach freigeben. Abgebrochene Ergebnisse nicht anzeigen. Bei asynchroner Arbeit Model-Identitaet, Version und Lebensdauer vor Rueckgabe pruefen.
- Anfragen mehrerer Models unabhaengig halten. Einen globalen Sequenzzaehler nicht unbesehen fuer alle Editor-Instanzen verwenden. Caches muessen Dokumentversion und fachlichen Kontext beruecksichtigen.
- Erwartete Abbrueche ruhig behandeln. Netzwerk-/Serverfehler duerfen die Eingabe nicht blockieren; leere Vorschlaege als Rueckfall sind moeglich, Fehler fuer die Fehlersuche trotzdem im vorhandenen Diagnoseweg erkennbar halten.

## Projekthinweise

Im Repository `poc-bau-api-test-ide` zuerst diese Stellen lesen und ihren aktuellen Stand bestaetigen:

- Editor-Komponente unter `frontend/src/`: Provider fuer `bau-dsl`, Prefix bis zum Cursor, Triggerzeichen und Mapping auf Monaco-Items.
- `Engine-Controller im Kotlin-Backend`: `POST /api/complete`, Request mit `projectId`, `source` und `line`, Response `label`, `insertText`, optional `startColumn`.
- Der bestehende Vertrag sendet den Quelltext nur bis zum Cursor. Das Backend verwendet die Laenge der aktuellen Zeile unter anderem zur Berechnung einer Einfuegespalte; voller Quelltext wuerde diese Annahme aendern.
- Eine gelieferte `startColumn` wird im Frontend fuer beide Range-Spalten verwendet und bedeutet damit Einfuegen ohne Ersetzen. Pruefe, ob dies fuer den jeweiligen Vorschlag gewollt ist.
- `Language.kt` und Registry liefern Variablensichtbarkeit und fachliche Vorschlagswerte. Diese Logik nicht im Frontend duplizieren.

## Pruefung

Pruefe den resultierenden Quelltext nach Annahme eines Vorschlags, nicht nur die angezeigte Liste: leere Zeile, Teilwort, Einrueckung, Cursor mitten in einer Zeile, Parameterwert, offene Interpolation und wiederholtes Ausloesen. Bei asynchronen Aenderungen schnelle Eingaben, Abbruch, Serverfehler und Model-Wechsel pruefen. Bei Backend-Aenderungen passende Vertrags-/Kontextfaelle testen und den Frontend-Build ausfuehren, wenn das Mapping betroffen ist.

Offizielle Referenzen bei Bedarf: [CompletionItemProvider](https://microsoft.github.io/monaco-editor/typedoc/interfaces/editor_editor_api.languages.CompletionItemProvider.html) und [registerCompletionItemProvider](https://microsoft.github.io/monaco-editor/typedoc/functions/editor_editor_api.languages.registerCompletionItemProvider.html).
