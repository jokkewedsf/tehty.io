// Schema check always; the live part runs when KENTTA_URL and KENTTA_API_KEY point at a Kenttä server.
const { test } = require('node:test');
const assert = require('node:assert');
const zapier = require('zapier-platform-core');
const schemaTools = require('zapier-platform-core/src/tools/schema');
const App = require('../index');

const appTester = zapier.createAppTester(App);
const live = process.env.KENTTA_URL && process.env.KENTTA_API_KEY;
const bundle = (inputData = {}) => ({ authData: { baseUrl: process.env.KENTTA_URL, apiKey: process.env.KENTTA_API_KEY }, inputData });

test('the app definition matches the Zapier schema', () => {
  // As Zapier's own "zapier validate": compile the app (functions become references), then check it.
  const errors = schemaTools.validateApp(schemaTools.compileApp(App));
  assert.deepStrictEqual(errors.map((e) => `${e.property} ${e.message}`), []);
});

test('a webhook body becomes one flat item', async () => {
  const items = await appTester(App.triggers.invoice_paid.operation.perform, { authData: {}, inputData: {},
    cleanedRequest: { id: 'evt_9', event: 'invoice.paid', createdAt: '2026-12-15T10:00:00Z', data: { number: 'L-1', total: 10 } } });
  assert.deepStrictEqual(items, [{ id: 'evt_9', event: 'invoice.paid', createdAt: '2026-12-15T10:00:00Z', number: 'L-1', total: 10 }]);
});

test('connection, create customer, find it, create a job, samples, bad key', { skip: !live }, async () => {
  const me = await appTester(App.authentication.test, bundle());
  assert.ok(me.company);
  const name = `Zapier Asiakas ${Date.now()}`;
  const customer = await appTester(App.creates.create_customer.operation.perform, bundle({ name, email: 'zap@example.fi', phone: '040 765 4321' }));
  assert.strictEqual(customer.name, name);
  const found = await appTester(App.searches.find_customer.operation.perform, bundle({ query: name.toLowerCase() }));
  assert.strictEqual(found[0].id, customer.id);
  const job = await appTester(App.creates.create_job.operation.perform, bundle({ name: 'Zapier-työ', customerId: customer.id, siteAddress: 'Katu 2, Espoo', startDate: '2027-01-15T08:00:00Z' }));
  assert.strictEqual(job.name, 'Zapier-työ');
  const samples = await appTester(App.triggers.survey_answered.operation.performList, bundle());
  assert.strictEqual(samples[0].stars, 5);
  await assert.rejects(appTester(App.authentication.test, { authData: { baseUrl: process.env.KENTTA_URL, apiKey: 'kt_wrong' }, inputData: {} }), /API-avain ei kelpaa/);
});
