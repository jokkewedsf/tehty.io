// Kenttä for Zapier. Authentication is an API key (Asetukset > Rajapinta, write access) and the
// company's Kenttä address. Triggers are REST hooks (instant); creates and the search use the public API.
const { version } = require('./package.json');
const { version: platformVersion } = require('zapier-platform-core');

const base = (bundle) => String(bundle.authData.baseUrl || '').trim().replace(/\/+$/, '');

const authentication = {
  type: 'custom',
  fields: [
    { key: 'baseUrl', label: 'Kentän osoite', required: true, type: 'string', default: 'https://',
      helpText: 'Yrityksenne Kenttä-osoite, esim. https://yritys.tehty.io' },
    { key: 'apiKey', label: 'API-avain', required: true, type: 'password',
      helpText: 'Luo avain Kentässä: Asetukset > Rajapinta > Uusi avain, oikeus "Luku ja kirjoitus".' },
  ],
  test: async (z, bundle) => (await z.request({ url: `${base(bundle)}/api/v1/auth/me` })).data,
  connectionLabel: '{{company}}',
};

const addApiKey = (request, z, bundle) => {
  if (bundle.authData && bundle.authData.apiKey) request.headers['X-Api-Key'] = bundle.authData.apiKey;
  request.headers.Accept = 'application/json';
  return request;
};

const handleErrors = (response, z) => {
  if (response.status === 401) throw new z.errors.RefreshAuthError('API-avain ei kelpaa tai se on poistettu.');
  if (response.status >= 400) {
    let message = `Kenttä vastasi ${response.status}`;
    try {
      const body = JSON.parse(response.content);
      if (body && body.message) message = body.message;
    } catch (e) { /* not JSON */ }
    throw new z.errors.Error(message, 'KenttaError', response.status);
  }
  return response;
};

/** Webhook body {id, event, createdAt, data} → one flat item, as Zapier shows fields. */
const flatten = (body) => Object.assign({ id: body.id, event: body.event, createdAt: body.createdAt }, body.data || {});

const SAMPLES = {
  'invoice.created': { invoiceId: 1048, number: 'L-1048', status: 'SENT', total: 1506, dueDate: '2026-12-31', customerId: 12, customerName: 'Asunto Oy Esimerkki', jobId: 2408 },
  'invoice.paid': { invoiceId: 1048, number: 'L-1048', status: 'PAID', total: 1506, dueDate: '2026-12-31', customerId: 12, customerName: 'Asunto Oy Esimerkki', jobId: 2408 },
  'job.completed': { jobId: 2408, name: 'Ilmalämpöpumpun asennus', customerId: 12, customerName: 'Asunto Oy Esimerkki', siteAddress: 'Esimerkkikatu 1, 00100 Helsinki' },
  'quote.accepted': { quoteId: 77, number: 'T-1077', title: 'Kylpyhuoneremontti', total: 12400, customerId: 12, customerName: 'Asunto Oy Esimerkki' },
  'survey.answered': { surveyId: 5, jobId: 2408, stars: 5, recommend: 10, comment: 'Siisti ja nopea työ.' },
};

const hookTrigger = (key, event, noun, label, description) => ({
  key,
  noun,
  display: { label, description },
  operation: {
    type: 'hook',
    performSubscribe: async (z, bundle) =>
      (await z.request({ url: `${base(bundle)}/api/v1/hooks`, method: 'POST', body: { url: bundle.targetUrl, event } })).data,
    performUnsubscribe: async (z, bundle) => {
      await z.request({ url: `${base(bundle)}/api/v1/hooks/${bundle.subscribeData.id}`, method: 'DELETE' });
      return {};
    },
    perform: (z, bundle) => [flatten(bundle.cleanedRequest)],
    performList: async (z, bundle) => [flatten((await z.request({ url: `${base(bundle)}/api/v1/hooks/samples/${event}` })).data)],
    sample: flatten({ id: `evt_sample_${event.replace('.', '_')}`, event, createdAt: '2026-12-15T10:00:00Z', data: SAMPLES[event] }),
  },
});

const triggers = [
  hookTrigger('invoice_created', 'invoice.created', 'Lasku', 'Uusi lasku', 'Kun laskusta tulee valmis (numero ja viite annettu).'),
  hookTrigger('invoice_paid', 'invoice.paid', 'Lasku', 'Lasku maksettu', 'Kun lasku merkitään maksetuksi tai tiliotteen maksu kattaa sen.'),
  hookTrigger('job_completed', 'job.completed', 'Työ', 'Työ valmis', 'Kun työn tilaksi tulee Valmis.'),
  hookTrigger('quote_accepted', 'quote.accepted', 'Tarjous', 'Tarjous hyväksytty', 'Kun asiakas hyväksyy tarjouksen.'),
  hookTrigger('survey_answered', 'survey.answered', 'Palaute', 'Asiakaspalaute saatu', 'Kun asiakas vastaa palautekyselyyn.'),
];

const createCustomer = {
  key: 'create_customer',
  noun: 'Asiakas',
  display: { label: 'Luo asiakas', description: 'Lisää asiakkaan Kenttään.' },
  operation: {
    inputFields: [
      { key: 'name', label: 'Nimi', required: true },
      { key: 'type', label: 'Asiakastyyppi', choices: { COMPANY: 'Yritys / taloyhtiö', PRIVATE: 'Yksityishenkilö', GOVERNMENT: 'Julkinen' }, default: 'COMPANY' },
      { key: 'businessId', label: 'Y-tunnus' },
      { key: 'email', label: 'Sähköposti' },
      { key: 'phone', label: 'Puhelin' },
      { key: 'address', label: 'Katuosoite' },
      { key: 'postalCode', label: 'Postinumero' },
      { key: 'city', label: 'Postitoimipaikka' },
    ],
    perform: async (z, bundle) =>
      (await z.request({ url: `${base(bundle)}/api/v1/customers`, method: 'POST', body: pick(bundle.inputData, ['name', 'type', 'businessId', 'email', 'phone', 'address', 'postalCode', 'city']) })).data,
    sample: { id: 12, name: 'Asunto Oy Esimerkki', email: 'isannointi@example.fi', phone: '040 123 4567' },
  },
};

const createJob = {
  key: 'create_job',
  noun: 'Työ',
  display: { label: 'Luo työ', description: 'Lisää työn (työmääräyksen) Kenttään, esim. uudesta tarjouspyynnöstä tai liidistä.' },
  operation: {
    inputFields: [
      { key: 'name', label: 'Työn nimi', required: true },
      { key: 'customerId', label: 'Asiakas', dynamic: 'find_customer_list.id.name', type: 'integer', helpText: 'Valitse asiakas tai jätä tyhjäksi ja anna asiakkaan nimi.' },
      { key: 'clientName', label: 'Asiakkaan nimi', helpText: 'Käytetään, jos asiakasta ei valita.' },
      { key: 'siteAddress', label: 'Työkohteen osoite' },
      { key: 'description', label: 'Kuvaus', type: 'text' },
      { key: 'startDate', label: 'Aloituspäivä', type: 'datetime' },
    ],
    perform: async (z, bundle) => {
      const body = pick(bundle.inputData, ['name', 'customerId', 'clientName', 'siteAddress', 'description']);
      if (bundle.inputData.startDate) body.startDate = String(bundle.inputData.startDate).slice(0, 10);
      if (!body.clientName && !body.customerId) body.clientName = body.name;
      return (await z.request({ url: `${base(bundle)}/api/v1/projects`, method: 'POST', body })).data;
    },
    sample: { id: 2408, code: 'TY-2408', name: 'Ilmalämpöpumpun asennus', clientName: 'Asunto Oy Esimerkki', status: 'PLANNING' },
  },
};

const listCustomers = async (z, bundle) => (await z.request({ url: `${base(bundle)}/api/v1/customers` })).data;

const findCustomer = {
  key: 'find_customer',
  noun: 'Asiakas',
  display: { label: 'Etsi asiakas', description: 'Etsii asiakkaan nimellä, sähköpostilla tai Y-tunnuksella.' },
  operation: {
    inputFields: [{ key: 'query', label: 'Nimi, sähköposti tai Y-tunnus', required: true }],
    perform: async (z, bundle) => {
      const q = String(bundle.inputData.query || '').trim().toLowerCase();
      return (await listCustomers(z, bundle)).filter((c) =>
        [c.name, c.email, c.businessId].some((v) => v && String(v).toLowerCase().includes(q))).slice(0, 10);
    },
    sample: { id: 12, name: 'Asunto Oy Esimerkki', email: 'isannointi@example.fi' },
  },
};

// A hidden trigger that fills the "Asiakas" dropdown in "Luo työ".
const customerList = {
  key: 'find_customer_list',
  noun: 'Asiakas',
  display: { label: 'Asiakkaat', description: 'Asiakaslista valintaa varten.', hidden: true },
  operation: { perform: listCustomers, sample: { id: 12, name: 'Asunto Oy Esimerkki' } },
};

function pick(input, keys) {
  const out = {};
  for (const k of keys) if (input[k] !== undefined && input[k] !== null && input[k] !== '') out[k] = input[k];
  return out;
}

module.exports = {
  version,
  platformVersion,
  authentication,
  beforeRequest: [addApiKey],
  afterResponse: [handleErrors],
  triggers: Object.fromEntries([...triggers, customerList].map((t) => [t.key, t])),
  creates: { [createCustomer.key]: createCustomer, [createJob.key]: createJob },
  searches: { [findCustomer.key]: findCustomer },
};
