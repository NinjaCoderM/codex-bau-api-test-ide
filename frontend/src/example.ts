export const example = `test "Freigegebenes Baudokument öffnen":
    init role="Sachbearbeiter" projectName="Baustelle Nord" contractor="Muster Bau GmbH" remVar="docId"
        expect status=201
        saveDraft role="Sachbearbeiter" documentId="\${docId}" description="Rohbau abgeschlossen"
            expect status=200
        approve role="Sachbearbeiter" documentId="\${docId}"
            expect status=200
        read role="Administrator" documentId="\${docId}"
            expect status=200
            expect description="Rohbau abgeschlossen"
            expect internalComment=""

test "Renderfehler nach Freigabe reproduzieren":
    init role="ErrorFall" projectName="Baustelle Nord" contractor="Muster Bau GmbH" remVar="docId"
        expect status=201
        saveDraft role="ErrorFall" documentId="\${docId}" description="Rohbau abgeschlossen"
            expect status=200
        approve role="ErrorFall" documentId="\${docId}"
            expect status=200
        read role="Administrator" documentId="\${docId}"
            expect status=500
            expect code="DOCUMENT_RENDER_ERROR"
            expect exceptionType="NullPointerException"`;
