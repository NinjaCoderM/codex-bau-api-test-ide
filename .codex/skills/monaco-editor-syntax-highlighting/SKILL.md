---
name: monaco-editor-syntax-highlighting
description: Syntax Highlighting fuer Monaco Editor erstellen oder reparieren, besonders Monarch-Tokenizer, String- und Interpolationszustaende, Token-Regeln und Themes fuer eigene Sprachen. Fuer Completion-Vorschlaege den Completion-Skill verwenden.
---

# Monaco Editor Syntax Highlighting

Klaere anhand echter Sprachbeispiele, welche Textteile welche Token erhalten sollen. Lies vorhandene Sprachregistrierung, Tokenizer, Theme und gegebenenfalls Grammatik/Parser. Tokenisierung, Farbdarstellung und semantische Analyse getrennt diagnostizieren: Ein korrektes Token kann durch das Theme oder semantische Tokens anders erscheinen.

## Tokenizer und Theme

- Fuer lexikalische Muster einer eigenen DSL den vorhandenen Monarch-Tokenizer erweitern. Semantische Tokens nur dann verwenden, wenn die gewuenschte Unterscheidung Symbolwissen oder Analyse benoetigt.
- Sprache mit der tatsaechlichen Model-Language-ID verbinden. `setMonarchTokensProvider` und alternative lexikalische Tokenizer nicht konkurrierend fuer dieselbe Sprache einsetzen.
- Monarch-Regeln werden innerhalb des aktiven Zustands in Reihenfolge ausgewertet. Spezifische Muster vor allgemeine Bezeichner setzen. Keywords ueber Grenzen beziehungsweise Keyword-Cases erkennen, damit Teilwoerter keine Keywords werden.
- Strings, Escapes, Kommentare und Interpolation bei Bedarf durch eigene Zustaende abbilden. Ein Regex fuer einen ganzen String verdeckt darin enthaltene Variablen; fuer `${name}` innerhalb von Strings gezielt in einen Interpolationszustand wechseln und danach zum String zurueckkehren.
- Zustaende muessen bei unvollstaendiger Eingabe sinnvoll weiterarbeiten. Pruefe fehlende Schlusszeichen, Escape am Zeilenende und mehrzeilige Konstrukte anhand der tatsaechlichen Sprachregeln.
- Jedes konsumierende Muster muss Fortschritt machen; vermeide unabsichtliche leere Treffer und teure Regex-Konstrukte bei langen Eingaben.
- Token-Namen mit Theme-Regeln abstimmen. Theme-Tokenfarben als Hexwerte ohne `#` angeben; Editor-UI-Farben im `colors`-Objekt mit `#`. Vorhandenes Theme-Verhalten und Vererbung beachten.
- Sprachkonfiguration fuer Klammern, Kommentare und Auto-Closing separat halten; sie ersetzt weder Tokenizer noch Parser.

## Projekthinweise

Im Repository `poc-bau-api-test-ide` gilt laut Spec: `bau-dsl`, `setMonarchTokensProvider` und `bau-lab`. Die Tokenisierung umfasst Keywords, Operationsnamen, `${...}`, Strings, Zahlen und Parameternamen vor `=`. Lies `Language.kt`, Registry und Beispiele, bevor du zulaessige Syntax annimmst. Backend-Validierung nur aendern, wenn die Aufgabe auch Sprachsemantik betrifft.

## Pruefung

Bei geaenderter Tokenisierung repraesentative Beispiele mit `monaco.editor.tokenize(source, languageId)` pruefen: Token-Typen und Grenzen fuer normalen Text, Keywords als Teil von Bezeichnern, leere/offene Strings, Escapes, Interpolation und Zeilenwechsel. Zusaetzlich die Darstellung im aktiven Theme im Browser pruefen, soweit verfuegbar. Nicht nur Farben anhand von Screenshots beurteilen.

Verwende die Typdefinitionen der installierten Monaco-Version. Weiterfuehrend bei Bedarf: [Monarch-Dokumentation](https://microsoft.github.io/monaco-editor/monarch.html) und [setMonarchTokensProvider](https://microsoft.github.io/monaco-editor/typedoc/functions/editor_editor_api.languages.setMonarchTokensProvider.html).
