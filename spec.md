# poc-bau-api-test-ide – PoC Implementation Specification

Version: 0.5  

Status: Implementierungsvorbereitung  

Ziel: Funktionsfähige lokale Webanwendung mit DSL-Editor und Mock-API

## 1. Architektur

Der PoC startet lokal das Frontend, die Test-Engine und die beiden Mock-Dienste für Document API und Schema and Permission API.

### Frontend

- Angular mit TypeScript

- Jede Angular-Komponente erhält eine eigene Datei. `main.ts` dient ausschließlich dem Start der Anwendung.

- Monaco Editor als DSL-Editor

- Autocomplete und Syntax-Highlighting

Das Syntax-Highlighting ist ein zentraler Bestandteil des DSL-Editors. Die hervorzuhebenden Begriffe, Textmuster, Token-Kategorien und ihre Darstellung können bereits vor der übrigen Implementierung separat ausgearbeitet und abgestimmt werden. Diese Festlegungen bilden anschließend die Grundlage für die Monaco-Sprachdefinition und das Editor-Theme.
Sprach-ID: `bau-dsl`. Theme: `bau-lab`. Die Tokenisierung erkennt DSL-Schlüsselwörter, Operations- und Parameternamen, Strings, Zahlen und Variablenreferenzen.

- DSL-Validierung

- Testausführung über einen Run-Button

- Testresultate und HTTP-Logs

#### Verbindliche Kommentare zur Monaco-Einbindung

Bei jeder Neuerstellung auf Grundlage dieser Spec sind die folgenden Kommentare wortgetreu in den erzeugten Quellcode aufzunehmen. Diese Vorgabe gilt auch bei Wiederverwendung der Spec mit anderen APIs.

In `frontend/src/index.html` unmittelbar vor dem Script-Tag, das den Monaco-Loader lädt:

```html
<!--loader.js Microsoft monaco-editor-->
```

Im TypeScript-Code unmittelbar vor dem Aufruf von `monaco.editor.create(...)` (in der Editor-Komponente):

```typescript
//monaco-editor https://microsoft.github.io/monaco-editor/typedoc/functions/editor_editor_api.editor.create.html
```

Die Kommentare kennzeichnen die Herkunft des Loaders und verweisen auf die API-Dokumentation der Editor-Erstellung. Sie müssen auch bei späteren Umstrukturierungen an den jeweiligen Einbindungsstellen erhalten bleiben.

weitere Kommentare 
 <!--- <base href="/" />: Legt / als Basis für relative URLs und Angular-Routen fest. Bei Hosting unter /meine-app/ wäre dieser Pfad entsprechend anzupassen.-->
    <base href="/" />
    <!--Passt die Darstellung an die Gerätebreite an und setzt den anfänglichen Zoom auf 100 %. Wichtig für die Darstellung auf Smartphones.-->
    <meta name="viewport" content="width=device-width,initial-scale=1" />

#### Kommentare zu Syntaxhervorhebung und Autovervollständigung

Bei jeder Neuerstellung und bei späteren Versionen sind auch die folgenden Kommentare wortgetreu an den jeweiligen Monaco-Aufrufen aufzunehmen und bei Umstrukturierungen beizubehalten:

Vor `monaco.languages.setMonarchTokensProvider(...)`:

```typescript
// Erkennt Textmuster und färbt sie über die Token-Kategorien des Themes ein.
```

Vor der Registrierung mit `monaco.languages.registerCompletionItemProvider(...)`:

```typescript
// Liefert Vorschläge für die Autovervollständigung über /api/complete.
```

#### Typisierte API-Pfade

Der Parameter `path` der Frontend-Hilfsfunktion `api<T>(...)` ist als Union der unterstützten String-Literale statt als allgemeiner Typ `string` zu definieren. Aktuell gilt:

```typescript
path: "complete" | "analyze" | "run"
```

Diese Typisierung ist bei Neuerstellungen und späteren Versionen beizubehalten. Bei Wiederverwendung mit anderen APIs ist die Union an die tatsächlich unterstützten Pfade anzupassen; der Kommentar zur Autovervollständigung ist bei einer Änderung ihres Endpunkts entsprechend zu aktualisieren.

Für die Projektauswahl erhält `GET /api/projects` einen eigenen typisierten GET-Aufruf. Die Union für die drei POST-Aufrufe gilt weiterhin. Der Request-Vertrag steht in Abschnitt 2.

### Backend

- Kotlin mit Spring Boot

- REST-Endpunkte zur Testausführung

- DSL Parser und Interpreter

- `ProjectRegistry` für Projekte und Workflows sowie `OpenApiOperationExtractor` für OpenAPI-Operationen

- Mock-API mit In-Memory-Datenhaltung

- Rollen- und Feldberechtigungen über die Schema and Permission API

Die Architektur ist so zu gestalten, dass die Mock-API später durch einen echten externen API-Server ersetzt werden kann.

Die Testengine muss die HTTP-Endpunkte tatsächlich aufrufen. Die Ergebnisse dürfen nicht durch fest einprogrammierte Erfolgsmeldungen simuliert werden.

### Lokaler Start und Stopp unter Windows

Bei jeder Neuerstellung der PowerShell-Skripte gelten folgende Vorgaben.

- `scripts/start.ps1` ermittelt für Document-Mock, Schema-and-Permission-Mock und Engine das Java-Installationsverzeichnis, etwa über die JVM-Eigenschaft `java.home`, und startet dessen `bin/java.exe` direkt. Der Oracle-Starter unter `javapath` kann beim Aufruf einen separaten JVM-Prozess erzeugen. Die Sitzungsdatei speichert pro Dienst die PID und Startzeit des tatsächlich gestarteten Prozesses.
- `scripts/stop.ps1` gleicht vor dem Beenden die gespeicherte PID und Startzeit ab und wartet, bis der zugehörige Prozess beendet ist. Dadurch stehen die Dienstports und die Backend-JAR für den nächsten Start oder Build wieder zur Verfügung.
- **Abnahme unter Windows.** Nach `start.ps1` stimmen die gespeicherten PIDs der beiden Mocks und der Engine mit den Prozessen überein, die auf ihren Ports lauschen. Nach `stop.ps1` sind die Ports frei und `start.ps1 -Build` kann die JAR neu packen und die Anwendung starten.

---

## 2. Eingaben und Projektkonfiguration

- [Document API](inputs/document-api.yaml) ist der HTTP-Vertrag des Testprojekts `document`. Der lokale Mock lauscht auf Port 8080.
- [Schema and Permission API](inputs/document-shema-permission-api.yaml) liefert Rollen und Feldberechtigungen. Ihr lokaler Mock lauscht auf Port 8081.
- [Testablauf](inputs/BeschreibungTestablauf.txt) beschreibt die zwei auszuführenden Szenarien.

Das Backend lädt die OpenAPI-3.1-Beschreibungen und die projektspezifische [Workflow-Datei](inputs/document.workflow.yaml) beim Start. Die Workflow-Datei verbindet `projectId` und Anzeigename mit den Diensten und deren relativ referenzierten OpenAPI-Dateien. Sie ordnet DSL-Aktionen den HTTP-Operationen zu. Jeder Aufruf referenziert den konfigurierten Dienst und dessen `operationId`. Der Workflow legt die Schrittfolge, Eingabebindungen, Ausgaben und die Bezugsantwort für Assertions fest. Methoden, Pfade, Parameter, JSON-Schemas, lokale Zieladressen und Beispiele stammen aus den OpenAPI-Dateien. Der `OpenApiOperationExtractor` löst lokale `$ref`-Verweise auf. Die `ProjectRegistry` verknüpft die extrahierten Operationsbeschreibungen mit den Workflow-Schritten und stellt die Projekte gemeinsam für Vorschläge, Validierung und Ausführung bereit.

`GET /api/projects` liefert `projectId` und Anzeigename der verfügbaren Testprojekte. `POST /api/complete`, `POST /api/analyze` und `POST /api/run` erwarten `projectId`; fehlende oder unbekannte Kennungen ergeben einen Request-Fehler. Die Schema and Permission API ist ein Dienst des Projekts `document`. Bei einem Projektwechsel behält der Editor den DSL-Text, validiert ihn erneut und verwirft verspätete Antworten für das vorherige Projekt.

Die Engine sucht beim Start im konfigurierten Eingabeverzeichnis (standardmäßig `inputs/`) nach `<project>.workflow.yaml`. `<project>` entspricht der `projectId` in der Workflow-Datei. Der Dateiname eines OpenAPI-Vertrags beginnt mit dieser Projektkennung und endet auf `-api.yaml`. Für den Hauptvertrag genügt `<project>-api.yaml`. Weitere Verträge verwenden `<project>-<dienst>-api.yaml`. Die Engine lädt die im Workflow referenzierten Verträge relativ zur Workflow-Datei. Doppelte Projektkennungen, abweichende Dateinamen sowie fehlende oder ungültige Referenzen führen zu einem Startfehler mit Projektkennung und betroffener Datei.

Ein Projekt kann seine OpenAPI-Dateien über die Projektkonfiguration austauschen. Für `document` lässt sich insbesondere `document-api.yaml` durch einen anderen OpenAPI-Vertrag ersetzen, indem die Projektkonfiguration und der Workflow angepasst werden. Für Abläufe mit den unterstützten Workflow-Funktionen genügen die OpenAPI-Dateien und der Workflow samt Projektzuordnung. IDE und Engine benötigen dafür keine Codeänderung.

### JSON-Vertrag zwischen IDE und Engine

| Endpunkt | Anfrage | Antwort |
|---|---|---|
| `GET /api/projects` | — | `{ projects: [{ projectId, displayName }] }` |
| `POST /api/complete` | `{ projectId, text, position }` | `{ items: [{ label, kind, insertText, range }] }` |
| `POST /api/analyze` | `{ projectId, text }` | `{ dslErrors: DslError[] }` |
| `POST /api/run` | `{ projectId, text }` | `RunResult` |

`text` enthält den vollständigen DSL-Text. `position` besteht aus `lineNumber` und `column`. `range` hat `startLineNumber`, `startColumn`, `endLineNumber` und `endColumn`. Zeilen und Spalten beginnen bei 1, Spalten zählen UTF-16-Codeeinheiten und das Bereichsende ist exklusiv. `insertText` ersetzt genau diesen Bereich. `kind` ist `action`, `parameter`, `value`, `variable` oder `keyword`. Die IDE übernimmt Vorschläge und Diagnosen für den jeweils angefragten Textstand, Cursor und das Projekt. Für die Analyse ist die Cursorposition unerheblich.

```typescript
type DslError = { code: string; message: string; range: SourceRange }
type ResultStatus = 'PASSED' | 'FAILED' | 'SKIPPED'
type RunResult = {
  status: 'INVALID' | 'PASSED' | 'FAILED'
  dslErrors: DslError[]
  tests: TestResult[]
  durationMs: number
}
type TestResult = {
  name: string
  testRailID?: string
  status: 'PASSED' | 'FAILED'
  actions: ActionResult[]
}
type ActionResult = {
  action: string
  status: ResultStatus
  message?: string
  steps: StepResult[]
  children: ActionResult[]
}
type StepResult = {
  id: string
  service: string
  operationId: string
  status: ResultStatus
  message?: string
  request?: { method: string; url: string; role?: string; body?: unknown }
  response?: { status: number; body?: unknown }
  durationMs?: number
}
```

`SourceRange` ist das oben definierte Positionsobjekt `range`. Bei `INVALID` enthält `dslErrors` die Diagnosen und `tests` ist leer. Bei `PASSED` und `FAILED` ist `dslErrors` leer und `tests` enthält Ergebnisse in Quelltextreihenfolge. Fehlende oder unbekannte `projectId` und strukturell ungültige Anfragen liefern HTTP 400 mit `{ code, message }`. Die drei Testlaufstatus werden in der JSON-Antwort von `/api/run` mit HTTP 200 zurückgegeben.

Der Ergebnisbaum zeigt Test, DSL-Aktion und deren HTTP-Schritte. Wenn der Berechtigungsdienst HTTP 200 liefert und die Berechtigungsprüfung fehlschlägt, hat der Schritt `status: FAILED` und `response.status: 200`. `message` beschreibt die verweigerte Berechtigung. Der folgende Document-Schritt hat `status: SKIPPED` und lässt `request` und `response` aus. Eine fehlgeschlagene DSL-Assertion erhält eine Meldung an der DSL-Aktion, beispielsweise mit Soll- und Istwert.

## 3. DSL und Editor

Die folgenden Aktionsnamen und Bindungen definieren das DSL-Beispiel für die Neuimplementierung.

| Aktion | OpenAPI-`operationId` | Eingaben und Ausgaben |
|---|---|---|
| `init` | `initDocument` | `role` → Header `X-Role`; `projectName` und `contractor` → JSON-Body; `remVar` speichert das Antwortfeld `documentId` |
| `saveDraft` | `saveDraft` | `role` → `X-Role`; `documentId` → Pfad; beschreibbare und vom Request-Schema akzeptierte Felder (z. B. `description`) → JSON-Body |
| `approve` | `approveDocument` | `role` → `X-Role`; `documentId` → Pfad |
| `read` | `getPublishedDocument` | `role` → `X-Role`; `documentId` → Pfad |

`test "Name":` eröffnet einen Testblock. Aktionen und Assertions erhalten vier Leerzeichen pro Ebene. Aktionen gleicher Einrückung laufen in Textreihenfolge. Unteraktionen dürfen die mit `remVar` exportierten Variablen ihrer übergeordneten Aktionen als `${name}` lesen. Variablen gelten innerhalb ihres Blocks und seiner Unterblöcke. Geschwisterblöcke und andere Tests erhalten ihren eigenen Kontext. Parameter werden als `name=wert` geschrieben. Strings stehen in doppelten Anführungszeichen, Statuscodes als Zahlen. `expect status=...` prüft den HTTP-Status der übergeordneten Aktion. Weitere `expect`-Parameter vergleichen entsprechende JSON-Felder der Antwort.

```text
test "Freigegebenes Baudokument öffnen":
    init role="Sachbearbeiter" projectName="Baustelle Nord" contractor="Muster Bau GmbH" remVar="docId"
        expect status=201
        saveDraft role="Sachbearbeiter" documentId="${docId}" description="Rohbau abgeschlossen"
            expect status=200
        approve role="Sachbearbeiter" documentId="${docId}"
            expect status=200
        read role="Administrator" documentId="${docId}"
            expect status=200
            expect description="Rohbau abgeschlossen"
            expect internalComment=""

test "Renderfehler nach Freigabe reproduzieren":
    init role="ErrorFall" projectName="Baustelle Nord" contractor="Muster Bau GmbH" remVar="docId"
        expect status=201
        saveDraft role="ErrorFall" documentId="${docId}" description="Rohbau abgeschlossen"
            expect status=200
        approve role="ErrorFall" documentId="${docId}"
            expect status=200
        read role="Administrator" documentId="${docId}"
            expect status=500
            expect code="DOCUMENT_RENDER_ERROR"
            expect exceptionType="NullPointerException"
```

Monaco bietet kontextabhängig Aktionen, Pflichtparameter, optionale Parameter, Rollenwerte und sichtbare Variablen an. Die Validierung prüft Einrückung, unbekannte Aktionen und Parameter, fehlende oder doppelte Parameter, Typen, Rollenwerte und den Variablenscope. Fehler werden an ihrer Quelltextposition angezeigt. Die Liste heißt im Code und in den JSON-Antworten für Analyse und Testlauf `dslErrors`. Bei gültiger DSL ist die Liste leer.

Für `saveDraft` leitet die IDE die benannten Eingabefelder aus dem Antwortschema von `getRolePermissions` in `document-shema-permission-api.yaml` ab, im Beispiel aus `RolePermissions.fields` nach Auflösung der `$ref`-Verweise. Der Workflow bindet diese Felder an den Request-Body der Document API. Deren Request-Schema bestimmt Typen, Pflichtfelder und weitere Eingaberegeln. `required` im Berechtigungsschema beschreibt die Berechtigungsantwort. Sobald die Rolle feststeht, bestimmt die tatsächliche HTTP-Antwort, welche gebundenen Felder die IDE mit `write: true` zur Eingabe anbietet. Vorschläge werden bei einem Rollenwechsel aktualisiert. Pfad-, Rollen- und sonstige DSL-Parameter ergeben sich weiterhin aus den Workflow-Bindungen und dem jeweiligen Operationsschema.

Ein `saveDraft` ohne Änderungsfeld verletzt `minProperties: 1` und erzeugt einen `dslError`. Steht die Rolle bei der Analyse fest, erzeugen auch ein ausdrücklich eingegebenes Feld ohne `write: true` und eine fehlgeschlagene Berechtigungsabfrage einen `dslError`. Wird die Rolle erst durch eine zur Laufzeit befüllte Variable bekannt, erfolgt die Rechteprüfung im Workflow-Schritt. Monaco markiert den betroffenen Text rot und zeigt den Fehlertext mit Zeile und Spalte in einer sichtbaren Fehlerliste. Ein Klick auf den Eintrag springt zur betroffenen Stelle.

## 4. Mock-Dienste und Rollenregeln

Der Workflow fragt die Rollenberechtigungen beim Vorspeichern und Lesen zuerst über `GET /roles/{roleId}/permissions` ab. Bei direktem HTTP-Zugriff setzt der Document Mock die Rechte ebenfalls anhand der Schema and Permission API durch. Die OpenAPI beschreibt auch `GET /roles`. `X-Role` simuliert den Rollenkontext im lokalen Mock. Lese- und Schreibrecht werden pro Feld getrennt ausgewertet.

| Rolle | `internalComment` lesen | `internalComment` schreiben | Anfangswert bei Initialisierung |
|---|---|---|---|
| Administrator | Ja | Ja | `""` |
| Sachbearbeiter | Nein | Ja | `""` |
| ErrorFall | Nein | Nein | `null` |

- `POST /documents/init` erzeugt einen Entwurf mit neuer `documentId` und `draftVersion=1` und liefert HTTP 201.
- `PUT /documents/{documentId}/draft` aktualisiert die gesendeten, erlaubten Felder. Ein ausgelassener `internalComment` behält seinen bisherigen Wert. Ein explizit gesendetes Feld ohne Schreibrecht führt zu HTTP 403.
- `POST /documents/{documentId}/approve` veröffentlicht die Entwurfsversion. Die Veröffentlichung übernimmt die gespeicherten Werte und liefert HTTP 200.
- `GET /documents/{documentId}` gibt die freigegebene Version mit rollenabhängiger Feldsicht zurück. Bei fehlendem Leserecht entfällt `internalComment` vollständig in der Antwort. Beim Administrator-Lesezugriff auf einen intern als `null` gespeicherten Kommentar liefert der Mock absichtlich HTTP 500 mit `code=DOCUMENT_RENDER_ERROR` und `exceptionType=NullPointerException`.
- `GET /documents/{documentId}/draft` und `POST /documents/search` gehören ebenfalls zum Document-Vertrag. Die beiden Beispieltests benötigen sie für ihre Hauptsequenz nicht.

## 5. Ausführung und Ergebnisse

![Flussdiagramm vom Bearbeiten der DSL über Analyse und Run bis zum Ergebnisbaum. DSL-Fehler werden im Editor angezeigt und blockieren die Ausführung.](docs/ablauf-testlauf.svg)

Ein bekannter `dslError` blockiert den Run-Button für den betroffenen Textstand. Vor jedem angenommenen Lauf analysiert die Engine den übermittelten Text erneut. Bei DSL-Fehlern liefert sie `INVALID`, die gefüllte Liste `dslErrors` und eine leere Testliste. Die Workflow-Schritte und Assertions entfallen vollständig. Eine für die Diagnose benötigte Berechtigungsabfrage gehört zur Analyse. Bei gültiger DSL führt die Engine die konfigurierten HTTP-Aufrufe aus, bindet Ausgabewerte gemäß Workflow und DSL-Kontext an nachfolgende Aufrufe und wendet die Assertions auf die jeweilige Antwort an. Eine erwartete HTTP-500-Antwort zählt als bestandener Schritt, wenn die dazugehörigen Assertions passen. Die Engine liefert den Gesamtstatus `PASSED` oder `FAILED`, die hierarchischen Test-, Aktions- und HTTP-Schrittergebnisse sowie die Laufzeit.

In der Ergebnisansicht lassen sich Aktion, Methode, URL, Request-Body, Response-Status, Response-Body, Dauer und Ergebnis pro Schritt aufklappen. Die Ansicht macht insbesondere sichtbar, welche Rolle die Anfrage verwendet hat und für welchen Schritt ein Sollwert abwich.

Der Ergebnisbaum zeigt einen konkreten Testlauf. Unter dem Test stehen die DSL-Aktionen. Darunter erscheinen die HTTP-Schritte und gegebenenfalls die eingerückten Unteraktionen. HTTP-Status und Prüfergebnis erhalten jeweils eine eigene Spalte.

![Ergebnisbaum für einen Laufzeitfehler beim Vorspeichern. Die Berechtigungsabfrage liefert HTTP 200 und die Prüfung schlägt fehl. Der Speicherschritt, die Freigabe und das Lesen werden übersprungen.](docs/ergebnisbaum.svg)

## 6. Abnahme

1. Die IDE kann das Projekt `document` auswählen. Der Editor vervollständigt Aktionen, Parameter und Rollen aus der Projektkonfiguration und zeigt DSL-Fehler unter `dslErrors` an.
2. Beide DSL-Beispiele rufen die Document API über HTTP auf. Jeder Test verwendet durchgehend seine eigene, zur Laufzeit erzeugte ID.
3. Nach dem Speichern und Freigeben liefert der Administrator-Lesezugriff für den Sachbearbeiter-Entwurf HTTP 200, die gespeicherte Beschreibung und `internalComment=""`.
4. Der Administrator-Lesezugriff für den ErrorFall-Entwurf liefert nach erfolgreichem Speichern und Freigeben HTTP 500 mit den zwei erwarteten Fehlerfeldern. Bei passenden Assertions besteht auch dieser Test.
5. Der Mock bezieht seine Feldrechte aus der Schema and Permission API. Initialisierung und Speichern geben Rollen ohne Leserecht das Feld `internalComment` nicht aus. Ein Schreibversuch ohne Recht ergibt HTTP 403. Die Tests unterscheiden ein ausgelassenes Feld, einen leeren String und `null`.

6. Ein zusätzlicher OpenAPI-Vertrag und sein Workflow lassen sich über die Projektkonfiguration ohne Codeänderung auswählen, im Editor ausfüllen und ausführen. Der Austausch des Document-Vertrags erfolgt ebenfalls über Projektkonfiguration und Workflow.
7. Beim Vorspeichern bietet die IDE für `Sachbearbeiter` das optionale Feld `internalComment` an. Für `ErrorFall` blendet die IDE dieses Feld aus. Beide Workflow-Aktionen `saveDraft` und `read` zeigen die Berechtigungsabfrage vor dem Document-Aufruf im Ergebnisbaum. Ein fehlgeschlagener Berechtigungsschritt überspringt den abhängigen Document-Aufruf sichtbar.
8. Ein zur Laufzeit fehlgeschlagenes `saveDraft` überspringt im Beispiel `approve` und `read`. Nachfolgende Aktionen mit geringerer Einrückung und der nächste Testblock bleiben ausführbar.
9. Für ein leeres `saveDraft` und für `internalComment` mit der bereits bekannten Rolle `ErrorFall` markiert der Editor die Fehlerstelle rot und zeigt den Fehlertext sichtbar an. Ein direkter `/api/run`-Aufruf mit demselben Text liefert `INVALID` und eine leere Testliste.

## 7. Anforderungen für die Neuimplementierung

### DSL und Ausführungsreihenfolge

Ein Test kann mehrere Aktionen und beliebig tief verschachtelte Unteraktionen enthalten. Aktionsparameter können in der Aktionszeile oder eingerückt darunter stehen. Der Parser erkennt Parameter und Unteraktionen anhand der Grammatik. Der Editor verwendet vier Leerzeichen pro Ebene und kann Tab-Eingaben entsprechend umwandeln. Eine optionale `testRailID` wird im Testergebnis angezeigt.

Die Engine prüft die Assertions einer Aktion vor ihren Unteraktionen. Schlägt die Aktion oder eine ihrer Assertions fehl, markiert die Engine die unmittelbar folgenden Aktionen mit gleicher oder größerer Einrückung als `SKIPPED`. Die Regel endet an der ersten nachfolgenden Aktion mit geringerer Einrückung oder am Ende des Testblocks. Ab der geringer eingerückten Aktion läuft die Ausführung einschließlich ihrer Unteraktionen weiter. Der nächste Testblock wird unabhängig ausgeführt. Jeder Test und jede Aktion erhält den passenden Ausführungskontext. Ein Variablenname in einem untergeordneten Scope darf den Wert im übergeordneten Scope für andere Zweige nicht verändern.

![Abbruch nach Einrückung. Nach dem Fehler in saveDraft auf Spalte 9 werden approve auf Spalte 13 und read auf Spalte 9 übersprungen. Beim nächsten init auf Spalte 5 läuft der Test weiter.](docs/abbruch-nach-einrueckung.svg)

Antwortprüfungen unterscheiden fehlende JSON-Felder, `null` und leere Strings. Ein HTTP-200-Ergebnis mit falschen oder fehlenden erwarteten Feldern führt zu `FAILED`. Für den Fehlerfall prüft die Engine HTTP 500 und die dokumentierten JSON-Felder.

### Workflow und Projektauswahl

Für eine Neuimplementierung liegen `bau.registry` und `bau.openapi` auf derselben Paketebene. Die Abhängigkeit läuft von `bau.registry` zu `bau.openapi`.

- `bau.registry.ProjectRegistry` lädt und validiert Workflows beim Start und stellt eine schreibgeschützte Map mit der `projectId` als Schlüssel bereit. Die Einträge unter `operations` in der Workflow-Datei sind DSL-Aktionen. Jede Aktion besteht aus Schritten, deren HTTP-Operation die Registry anhand von `service` und `operationId` zuordnet.
- `bau.openapi.OpenApiOperationExtractor` verarbeitet je Aufruf ein eingelesenes OpenAPI-Dokument und optional eine abweichende Basis-URL. Er löst lokale `$ref`-Verweise auf und liefert eine Map mit der `operationId` als Schlüssel. Das Modell `Operation` liegt im selben Paket.

Die Workflow-Konfiguration unterstützt Aktionen mit einem oder mehreren HTTP-Aufrufen, benannte Varianten, konstante Werte und Eingaben aus der DSL. Sie kann Werte aus JSON-Antworten oder HTTP-Headern extrahieren und an spätere Pfad-, Query-, Header- und Body-Parameter binden. Der Workflow benennt die für DSL-Assertions maßgebliche Antwort. Benannte Varianten stehen als Map `variants` unter einer Aktion. Jede Variante kann Eigenschaften der Aktion überschreiben, etwa ihre gesamte Schrittliste. Die IDE und die DSL verwenden den Namen `<aktion>-<variante>`. Beim Start werden die Referenzen auf Operationen und Parameter geprüft und die Eingabestreams geschlossen.

![Berechtigungsprüfung beim Vorspeichern und Lesen. Die Engine fragt die Schema and Permission API ab und ruft bei ausreichenden Rechten die Document API auf.](docs/berechtigungspruefung.svg)

Der Workflow `document.workflow.yaml` steuert den Zugriff auf beide Dienste:

- `saveDraft` ruft `getRolePermissions` mit der gewählten Rolle auf. Die Engine prüft anhand der Antwort das Operationsrecht und `write` für die im Request gesetzten Dokumentfelder. Bei Erfolg bindet sie diese Felder an den Document-Aufruf `saveDraft`.
- `read` ruft `getRolePermissions` mit der gewählten Rolle auf und prüft das Operationsrecht. Danach ruft die Engine `getPublishedDocument` mit demselben Rollenkontext auf. Der Workflow prüft bei erfolgreicher Dokumentantwort, dass Felder ohne Leserecht fehlen, und verwendet die Document-Antwort für DSL-Assertions.
- Bei einem technischen Fehler der Berechtigungsabfrage oder verweigerter Berechtigung schlägt der Berechtigungsschritt fehl und der abhängige Document-Aufruf wird übersprungen. Die direkte HTTP-Abnahme des Document Mocks prüft weiterhin HTTP 403 für unerlaubte Schreibzugriffe.

`assertResponse` verweist auf die ID des Schritts, dessen Antwort die DSL-Assertions prüfen. `statusFromAssertion` erlaubt, dass ein explizites `expect status=…` den Standardstatus dieses Schritts ersetzt, sofern der Status für die Operation dokumentiert ist. Die Prüfung der Leserechte bleibt über ihren eigenen Status auf die erfolgreiche Dokumentantwort beschränkt.

Ein weiteres Testprojekt lässt sich für bereits unterstützte Aufrufe und Bindungen über OpenAPI und eine Workflow-Datei ergänzen. Die Projektauswahl gilt pro Editor-Tab. Beim Wechsel bleiben Text und Bearbeitungsstand erhalten. Vorschläge, Validierung und Ausführung verwenden dasselbe Projekt aus der `ProjectRegistry`.

### Editor und Präsentation

Die Editor-Komponente erhält eine eigene Datei. Syntax-Highlighting, Formatierung, Autovervollständigung und Inline-Fehlermeldungen verwenden dieselben Sprachregeln. Completion berücksichtigt Cursorposition und Sichtbarkeit, schlägt passende Parameter und Werte vor und ersetzt nur den eingegebenen Präfix. Syntaxfehler und fachliche DSL-Fehler zeigen Zeile, Spalte und Meldung. Der aktuelle Testfall, sein Gesamtstatus und die Details pro Schritt sind in der Ergebnisansicht erkennbar.

Für die Präsentation verwendet die Oberfläche neutrale Bezeichnungen und die beiden Beispielabläufe aus Abschnitt 3. Abschnitt 4 beschreibt die Rollen und das absichtlich ausgelöste Fehlerverhalten. Ein Abnahmetest prüft zusätzlich, dass bei einem HTTP-200-Aufruf mit abweichendem JSON ein nachvollziehbarer Assertion-Fehler erscheint.

### Abnahme und Implementierungsreihenfolge

1. Document Mock und Schema and Permission Mock gegen die mitgelieferten Verträge implementieren und ihre Rollenregeln über HTTP testen.
2. `OpenApiOperationExtractor`, `ProjectRegistry` und Workflow-Konfiguration ergänzen. DSL-Parser, Scopes, Assertions und HTTP-Ausführung mit Backend-Tests abdecken.
3. Angular und Monaco mit Editor-Komponente, Projektauswahl, Formatierung, Highlighting, Completion und Inline-Diagnosen aufbauen.
4. Ergebnisbaum, aufklappbare HTTP-Details und Windows-Startskripte ergänzen. Die beiden Beispieltests und den Assertion-Fehler im Browser prüfen.
