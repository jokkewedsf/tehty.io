# Pricing plan

A proposal for selling Kenttä to trade companies so that every customer is profitable, including the ones that use AI a lot. Prices are per company per month, VAT 0 % (B2B). Numbers marked *estimate* need checking against real use once the first customers are on the service.

## Principles

1. **Customers pay for a plan, not for tokens.** Tradespeople should never have to think about AI costs. Each plan includes a monthly amount of **AI-luonnoksia** (AI drafts), shown as a simple counter.
2. **AI that is not paid for is never run.** When a company's drafts run out, AI buttons say so. A company can buy more or turn on automatic top-up with a monthly ceiling it sets itself. This is the rule that protects the margin.
3. **Included AI costs at most about 15 % of the plan price,** even when a company uses all of it.
4. **Extra drafts are sold at 2.5–4 times their cost.**
5. **Features that save the office the most time go in the higher plans.** Field work stays in every plan, so a company never has to choose which technicians get the app.

## What one AI draft costs us

Claude Opus 5.5 costs $4 per million input tokens and $20 per million output tokens. Thinking counts as output.

| Feature | Typical size | Cost per draft (*estimate*) | Credits |
| --- | --- | --- | --- |
| Diary from notes, task list, work description, column matching | 2–5k input, 0.5–2k output | 0.02–0.06 € | 1 |
| Diary or form with 1–3 photos, job status summary, complaint | 5–10k input, 1–3k output | 0.05–0.10 € | 2 |
| Billing check, supplier invoice PDF, quote request with photos | 10–25k input, 1–4k output | 0.08–0.20 € | 3 |

**One credit ≈ 0.05 € of cost** (*estimate*). Heavier features use more credits, so cost stays in proportion. The run log already records the real cost of every draft, so the credit sizes can be checked after the first month and adjusted from Ylläpito.

A company with 5 technicians who each write a daily diary with photos (5 × 20 × 2 = 200 credits), plus an office that checks 20 invoices and reads 30 supplier invoices (150 credits), uses about **350 credits ≈ 17 € a month**.

## Plans

| | **Perus** | **Pro** | **Yritys** |
| --- | --- | --- | --- |
| Price per month | 59 € | 129 € | 249 € |
| Price per month, paid yearly | 49 € | 108 € | 208 € |
| Users included | 3 | 10 | 25 |
| Extra user | 12 € | 10 € | 8 € |
| AI drafts per month | 50 credits | 400 credits | 1 200 credits |
| Our AI cost if fully used (*estimate*) | 2.50 € (4 %) | 20 € (15 %) | 60 € (24 %, see below) |
| Files | 5 GB | 25 GB | 100 GB |

Yritys looks expensive on AI, but large companies rarely use all of it, and the extra users and the yearly price make up for it. If the first months show heavy use, lower Yritys to 1 000 credits.

### Oma palvelin (own server): the top plan, sold by us

For larger companies, housing companies' maintenance firms and public-sector buyers who ask for their data on a server of their own. It is still SaaS: we run, back up and update it; the customer only uses it.

| | **Oma palvelin** |
| --- | --- |
| Price per month | 790 € (658 € paid yearly) |
| One-time setup | 2 500 € |
| Users included | 50, extra user 6 € |
| AI drafts per month | 3 000 credits |
| Files | 500 GB |
| Everything in Yritys | ✓ |
| Own server and own database (EU), own address or domain | ✓ |
| Updates scheduled with the customer, named contact person | ✓ |

- **Not self-service.** The owner sees the plan in Asetukset > Paketti with "Sovitaan myynnin kanssa"; only a platform admin can set it (Ylläpito), after the contract and setup.
- **Our running cost (*estimate*, check current prices):** a web service and a managed PostgreSQL database on Render in the EU, roughly 60–120 € a month together, plus AI use (up to about 150 € if all 3 000 credits are used) and about half a day of work a month. That leaves roughly 450–550 € a month. The setup fee pays for setting it up and moving the data (about 2–3 days).
- **Why this plan sells:** it answers "where is our data and who else is on the server?", which large customers and tenders ask; it raises the average price without building another product; and the same code runs it, so there is nothing separate to maintain.
- How to set one up: DEPLOYMENT.md, "Oma palvelin".

**Kokeilu (trial):** 30 days of Pro, 100 credits, up to 5 users, no card needed. When it ends, the company picks a plan; until then, data is read-only for 30 days and then deleted (GDPR).

### What is in each plan

| Feature | Perus | Pro | Yritys |
| --- | :---: | :---: | :---: |
| Jobs, job page, diary, files, sign-offs, complaints | ✓ | ✓ | ✓ |
| Oma päivä on the phone, offline hours, home-screen app | ✓ | ✓ | ✓ |
| Hours and approval, materials, invoices with reference number and barcode | ✓ | ✓ | ✓ |
| Quotes and customer portal | ✓ | ✓ | ✓ |
| Built-in forms with PDF reports | ✓ | ✓ | ✓ |
| Import from Excel and CSV | ✓ | ✓ | ✓ |
| Calendar link (iCal) | ✓ | ✓ | ✓ |
| AI drafts | 50 | 400 | 1 200 |
| Schedule and dispatch board | ✓ | ✓ | ✓ |
| Quote pipeline with follow-ups and win rate | ✓ | ✓ | ✓ |
| Work boards (Taulut) | 1 board | ✓ | ✓ |
| Budgets and cost tracking (Talo80), purchase invoices | – | ✓ | ✓ |
| Purchase orders to suppliers | – | ✓ | ✓ |
| Fixed-price contracts: payment schedules, extra work approval | – | ✓ | ✓ |
| Company's own form templates | – | ✓ | ✓ |
| Google and Outlook calendar sync | – | ✓ | ✓ |
| Map view (Kartta, roadmap) | – | ✓ | ✓ |
| Native iPhone and Android apps (roadmap) | – | ✓ | ✓ |
| Own domain (for example tyot.yritys.fi) | – | – | ✓ |
| Invoices to accounting and Maventa as Finvoice files; supplier e-invoices in | ✓ | ✓ | ✓ |
| Live API connections to Procountor, Netvisor, Fennoa, Easor, Fivaldi, Maventa (as vendor access arrives) | – | – | ✓ |
| Public API and webhooks (roadmap) | – | – | ✓ |
| Audit log export, priority support by phone | – | – | ✓ |

## Paid extras

| Extra | Price | Our cost | Why |
| --- | --- | --- | --- |
| AI pack: 500 credits | 49 € | about 25 € | 2× at worst, usually more because packs are not used up |
| Automatic AI top-up | 0.12 € per credit, monthly ceiling set by the owner | about 0.05 € | 2.4× margin, no surprise bills |
| Extra storage 50 GB | 9 € / month | about 1–2 € | |
| E-invoice sending (Finvoice), roadmap | 0.35 € per invoice | 0.10–0.20 € (operator) | |
| Map routing for a whole team, roadmap | included in Pro, heavy use 19 € / month | depends on the routing provider | |
| Data import service: we import the old system's data | 290 € one-off | about 2–3 hours of work | |
| Onboarding session (1.5 h, remote) | 190 € one-off | | Free with yearly Yritys |

## How this compares

Fisas charged 69 € and 119 € a month when we looked earlier. Perus is below their entry price, and Pro sits close to their upper plan while including more (budgets, purchase orders, AI). The per-user prices keep a 3-person company cheap and still grow with bigger customers.

## Margin check

| Example company | Plan and extras | Revenue / month | AI cost | Hosting share (*estimate*) | Gross margin |
| --- | --- | --- | --- | --- | --- |
| 2 people, light AI use | Perus | 59 € | 1 € | 3 € | 93 % |
| 8 people, daily diaries with photos | Pro | 129 € | 17 € | 6 € | 82 % |
| 8 people, AI used very heavily | Pro + AI pack | 178 € | 45 € | 6 € | 71 % |
| 30 people, everything | Yritys + 5 users | 289 € | 50 € | 15 € | 78 % |

Hosting (Render web service and PostgreSQL, email, file storage) is shared by all companies. It is about 60–120 € a month at first, so it is covered from the second or third customer.

## How it works in the app (Phase 10)

- **Plans** are in `billing/Plan.java`; change prices there and here together. The trial has Pro features and 100 credits for 30 days; when it ends, the company keeps Perus features without AI until the owner picks a plan.
- **Locked features**: on a smaller plan, a feature's saved data stays readable, but changes are refused with a message that names the plan that has it, and the screen shows a "kuuluu Pro-pakettiin" note.
- **AI credits**: the month's credits are used first, then bought packs (they do not expire), then automatic top-up up to the owner's monthly ceiling. Drafts that fail or are refused use no credits. Credit sizes per feature are set in Ylläpito > Tekoäly.
- **Owner** (Asetukset > Paketti): plan and monthly or yearly billing, users, credits left, packs, top-up, next invoice.
- **Platform admin** (Ylläpito > Laskutus): each company's month (plan, extra users, AI purchases, our AI cost, margin) and a CSV for invoicing. A company's plan or trial end can be set from its panel.
- **Not yet**: card payments. Until a payment provider is connected, customers are invoiced monthly from the CSV. A yearly plan is shown and reported at its monthly-equivalent price; invoice it once a year as 12 months.

## What the app needs for this (original plan)

1. Plans on companies: trial, Perus, Pro, Yritys, with user limits and features switched on by plan. The feature switches built in Phase 4 do most of the work.
2. AI credits instead of euros: each feature has a credit size, editable in Ylläpito > Tekoäly. The monthly counter, packs and automatic top-up with the owner's ceiling. The euro cost is still logged, so we see our margin per company.
3. Upgrade prompts where a locked feature would be: "Saatavilla Pro-paketissa", not hidden buttons.
4. Stripe for card payments and invoices, with Finnish VAT, a yearly-payment discount and a receipt in Finnish.
5. Ylläpito shows revenue, AI cost and margin per company each month.

## Levers if AI costs come in higher than estimated

- Lower the effort for simple features (task list, work description, column matching) in Ylläpito > Tekoäly.
- Use a cheaper model for simple features. That trades some draft quality for cost; test on real drafts before switching.
- Prompt caching for the long instructions. Each feature's instructions are short today, so this saves little until they grow.
- Raise a feature's credit size.
