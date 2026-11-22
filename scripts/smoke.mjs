import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const engine = 'http://127.0.0.1:8090';
const documents = 'http://127.0.0.1:8080';
const permission = 'http://127.0.0.1:8081';
const spec = await readFile(new URL('../spec.md', import.meta.url), 'utf8');
const examples = spec.match(/^test "Freigegebenes Baudokument öffnen":\r?\n[\s\S]*?(?=^\x60{3})/m)[0].trimEnd();

async function send(url, method = 'GET', body, role, expected = 200) {
  const response = await fetch(url, {
    method,
    headers: { ...(role && { 'X-Role': role }), ...(body && { 'Content-Type': 'application/json' }) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const result = await response.json();
  assert.equal(response.status, expected, JSON.stringify(result));
  return result;
}

const api = (route, text, extra) => send(engine + '/api/' + route, 'POST', { projectId: 'document', text, ...extra });
const list = await send(engine + '/api/projects');
assert.deepEqual(list.projects, [{ projectId: 'document', displayName: 'Baudokumente' }]);
assert.equal((await send(permission + '/roles')).roles.length, 3);
assert.equal((await send(permission + '/roles/ErrorFall/permissions')).fields.internalComment.write, false);
assert.equal((await send(permission + '/roles/Unbekannt/permissions', 'GET', undefined, undefined, 404)).code, 'ROLE_NOT_FOUND');

const entity = '/documents';
const init = await send(documents + entity + '/init', 'POST', {
  projectName: 'Smoke Test',
  contractor: 'Muster Bau',
}, 'ErrorFall', 201);
assert.equal(Object.hasOwn(init, 'internalComment'), false);
const draftUrl = documents + entity + '/' + init.documentId + '/draft';
assert.equal((await send(draftUrl, 'GET', undefined, 'Administrator')).internalComment, null);
assert.equal((await send(draftUrl, 'PUT', { internalComment: 'Sperrtest' }, 'ErrorFall', 403)).code, 'FORBIDDEN');
assert.equal((await send(draftUrl, 'PUT', { internalComment: '' }, 'Administrator')).internalComment, '');

const result = await api('run', examples);
assert.equal(result.status, 'PASSED', JSON.stringify(result, null, 2));
const idList = [];
for (const [index, test] of result.tests.entries()) {
  const [initAction] = test.actions;
  const [draft, approve, read] = initAction.children;
  const [initStep] = initAction.steps;
  const id = initStep.response.body.documentId;
  idList.push(id);
  assert.ok(draft.steps[1].request.url.includes(id));
  assert.ok(approve.steps[0].request.url.includes(id));
  assert.ok(read.steps[1].request.url.includes(id));
  assert.equal(draft.steps[0].operationId, 'getRolePermissions');
  assert.equal(read.steps[0].operationId, 'getRolePermissions');
  assert.equal(read.steps[1].response.status, index === 0 ? 200 : 500);
}
assert.equal(new Set(idList).size, 2);

const denied = examples.replace('role="ErrorFall" documentId=', 'role="ErrorFall" internalComment="Sperrtest" documentId=');
const invalid = await api('run', denied);
assert.equal(invalid.status, 'INVALID');
assert.equal(invalid.dslErrors[0].code, 'FIELD_FORBIDDEN');
assert.deepEqual(invalid.tests, []);
const empty = await api('analyze', examples.replace(' description="Rohbau abgeschlossen"', ''));
assert.ok(empty.dslErrors.some(error => error.code === 'EMPTY_BODY'));

const mismatch = examples.replace(/(saveDraft[^\n]+\r?\n\s+expect status=200)/, '$1\n            expect description="Falscher Wert"');
const failed = await api('run', mismatch);
assert.equal(failed.status, 'FAILED');
assert.deepEqual(failed.tests[0].actions[0].children.map(action => action.status), ['FAILED', 'SKIPPED', 'SKIPPED']);
assert.match(failed.tests[0].actions[0].children[0].message, /erwartet.*Falscher Wert/);
assert.equal(failed.tests[1].status, 'PASSED');

for (const [role, allowed] of [['Sachbearbeiter', true], ['ErrorFall', false]]) {
  const text = 'test "Vorschlag":\n    saveDraft role="' + role + '" int';
  const result = await api('complete', text, { position: { lineNumber: 2, column: text.split('\n')[1].length + 1 } });
  const item = result.items.find(candidate => candidate.label === 'internalComment');
  assert.equal(!!item, allowed);
  if (item) assert.equal(item.range.endColumn - item.range.startColumn, 3);
}
const deeperFailure = mismatch.indexOf('\n\ntest "Renderfehler');
const continuation = '\n    init role="Sachbearbeiter" projectName="Weiter" contractor="Muster Bau GmbH"\n        expect status=201';
const resumed = await api('run', mismatch.slice(0, deeperFailure) + continuation + mismatch.slice(deeperFailure));
assert.equal(resumed.tests[0].status, 'FAILED');
assert.equal(resumed.tests[0].actions[1].status, 'PASSED');
const multiline = 'test "Vorschlag":\n    saveDraft\n        role="Sachbearbeiter"\n        int';
const context = await api('complete', multiline, { position: { lineNumber: 4, column: 12 } });
assert.ok(context.items.some(item => item.label === 'internalComment'));

console.log('HTTP-Abnahme bestanden: Rollen, Feldsicht, HTTP 403, beide DSL-Beispiele, DSL-Fehler, Abbruch und Completion.');

