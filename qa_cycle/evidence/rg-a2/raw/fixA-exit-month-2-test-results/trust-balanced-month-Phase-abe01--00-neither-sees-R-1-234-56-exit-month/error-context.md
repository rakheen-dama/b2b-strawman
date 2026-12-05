# Instructions

- Following Playwright test failed.
- Explain why, be concise, respect Playwright best practices.
- Provide a snippet of code with the fix, if possible.

# Test info

- Name: trust-balanced-month.spec.ts >> Phase 92 exit — one balanced month (§16.9.6) >> 19 · portal: Ndlovu sees R 380,00 s86(4) interest only; Khumalo R 95,00, R 31 000,00 + R 20 095,00 = R 51 095,00; neither sees R 1 234,56
- Location: e2e/tests/legal-lifecycle/trust-balanced-month.spec.ts:1912:7

# Error details

```
Error: expect(locator).toHaveText(expected) failed

Locator: getByLabel('Current balance')
Expected pattern: /^[\s\u00a0\u202f]*(?<![-−])R[\s\u00a0\u202f]?69[\s\u00a0\u202f,.]?380[,.]00(?!\d)[\s\u00a0\u202f]*$/
Timeout: 10000ms
Error: element(s) not found

Call log:
  - Expect "toHaveText" with timeout 10000ms
  - waiting for getByLabel('Current balance')


Call Log:
- Timeout 90000ms exceeded while waiting on the predicate
```

# Page snapshot

```yaml
- generic [active] [ref=e1]:
  - link "Skip to content" [ref=e2] [cursor=pointer]:
    - /url: "#main-content"
  - generic [ref=e3]:
    - generic [ref=e6]:
      - generic [ref=e7]:
        - generic [ref=e9]: Kazi
        - generic [ref=e12]: E2E Test Organization
        - list [ref=e13]:
          - listitem [ref=e14]:
            - button "Search, Command K" [ref=e15]:
              - img [ref=e16]
              - generic [ref=e19]: Search...
              - generic [ref=e20]: ⌘K
      - navigation "Main navigation" [ref=e22]:
        - generic [ref=e24]:
          - button "Today" [expanded] [ref=e25]:
            - text: Today
            - img [ref=e26]
          - list [ref=e30]:
            - listitem [ref=e31]:
              - link "Home" [ref=e32] [cursor=pointer]:
                - /url: /org/e2e-test-org/dashboard
                - img [ref=e33]
                - generic [ref=e36]: Home
            - listitem [ref=e37]:
              - link "My work" [ref=e38] [cursor=pointer]:
                - /url: /org/e2e-test-org/my-work
                - img [ref=e39]
                - generic [ref=e42]: My work
            - listitem [ref=e43]:
              - link "Diary" [ref=e44] [cursor=pointer]:
                - /url: /org/e2e-test-org/diary
                - img [ref=e45]
                - generic [ref=e47]: Diary
        - generic [ref=e49]:
          - button "Matters" [expanded] [ref=e50]:
            - text: Matters
            - img [ref=e51]
          - list [ref=e55]:
            - listitem [ref=e56]:
              - link "Matters" [ref=e57] [cursor=pointer]:
                - /url: /org/e2e-test-org/matters
                - img [ref=e58]
                - generic [ref=e62]: Matters
            - listitem [ref=e63]:
              - link "New matter" [ref=e64] [cursor=pointer]:
                - /url: /org/e2e-test-org/matters/new
                - img [ref=e65]
                - generic [ref=e66]: New matter
            - listitem [ref=e67]:
              - link "Conflict check" [ref=e68] [cursor=pointer]:
                - /url: /org/e2e-test-org/conflict-check
                - img [ref=e69]
                - generic [ref=e73]: Conflict check
            - listitem [ref=e74]:
              - link "Adverse parties" [ref=e75] [cursor=pointer]:
                - /url: /org/e2e-test-org/legal/adverse-parties
                - img [ref=e76]
                - generic [ref=e81]: Adverse parties
            - listitem [ref=e82]:
              - link "AI reviews" [ref=e83] [cursor=pointer]:
                - /url: /org/e2e-test-org/ai/reviews
                - img [ref=e84]
                - generic [ref=e87]: AI reviews
        - generic [ref=e89]:
          - button "Clients" [expanded] [ref=e90]:
            - text: Clients
            - img [ref=e91]
          - list [ref=e95]:
            - listitem [ref=e96]:
              - link "Clients" [ref=e97] [cursor=pointer]:
                - /url: /org/e2e-test-org/clients
                - img [ref=e98]
                - generic [ref=e102]: Clients
            - listitem [ref=e103]:
              - link "FICA & compliance" [ref=e104] [cursor=pointer]:
                - /url: /org/e2e-test-org/compliance
                - img [ref=e105]
                - generic [ref=e108]: FICA & compliance
            - listitem [ref=e109]:
              - link "Data requests" [ref=e110] [cursor=pointer]:
                - /url: /org/e2e-test-org/compliance/requests
                - img [ref=e111]
                - generic [ref=e114]: Data requests
        - button "Fees" [ref=e117]:
          - text: Fees
          - img [ref=e118]
        - button "Trust" [ref=e122]:
          - text: Trust
          - img [ref=e123]
        - button "Firm" [ref=e127]:
          - text: Firm
          - img [ref=e128]
      - generic [ref=e130]:
        - list [ref=e131]:
          - listitem [ref=e132]:
            - link "Platform Admin" [ref=e133] [cursor=pointer]:
              - /url: /platform-admin/access-requests
              - img [ref=e134]
              - generic [ref=e136]: Platform Admin
        - list [ref=e137]:
          - listitem [ref=e138]:
            - link "Notifications" [ref=e139] [cursor=pointer]:
              - /url: /org/e2e-test-org/notifications
              - img [ref=e140]
              - generic [ref=e143]: Notifications
        - generic [ref=e144]:
          - generic [ref=e145]: AO
          - generic [ref=e146]:
            - paragraph [ref=e147]: Alice Owner
            - paragraph [ref=e148]: alice@e2e-test.local
    - generic [ref=e149]:
      - banner [ref=e150]:
        - button "Toggle menu" [ref=e151]:
          - img
          - generic [ref=e152]: Toggle menu
        - navigation "Breadcrumb" [ref=e153]:
          - link "E2E Test Organization" [ref=e154] [cursor=pointer]:
            - /url: /org/e2e-test-org/dashboard
          - generic [ref=e155]:
            - img [ref=e156]
            - link "Reports" [ref=e158] [cursor=pointer]:
              - /url: /org/e2e-test-org/reports
          - generic [ref=e159]:
            - img [ref=e160]
            - generic "Section 35 Data Pack" [ref=e162]
        - generic [ref=e163]:
          - button "Search, Command K" [ref=e164]:
            - img [ref=e165]
            - generic [ref=e168]: Search
            - generic: ⌘K
          - button "Notifications" [ref=e170]:
            - img
            - generic [ref=e171]: 21 unread notifications
            - generic [ref=e172]: "21"
          - generic [ref=e174]: e2e-test-org
          - button "AO" [ref=e176]
      - main [ref=e177]:
        - generic [ref=e180]:
          - link "Back to Reports" [ref=e182] [cursor=pointer]:
            - /url: /org/e2e-test-org/reports
            - img [ref=e183]
            - text: Back to Reports
          - generic [ref=e185]:
            - heading "Section 35 Data Pack" [level=1] [ref=e186]
            - paragraph [ref=e187]: Composite report combining all trust sub-reports for Section 35 compliance.
          - generic [ref=e188]:
            - generic [ref=e189]:
              - generic [ref=e190]:
                - generic [ref=e191]:
                  - generic [ref=e192]: Trust Account
                  - generic [ref=e193]:
                    - combobox "Trust Account" [ref=e194]:
                      - text: Section 86(4) investment — Khumalo · ••••0002
                      - img
                    - button "Clear selection" [ref=e195]:
                      - img
                - generic [ref=e196]:
                  - generic [ref=e197]:
                    - text: Financial Year End
                    - generic [ref=e198]: "*"
                  - textbox "Financial Year End *" [ref=e199]: 2026-11-30
              - button "Run Report" [ref=e200]
            - generic [ref=e201]:
              - button "Export CSV" [ref=e202]:
                - img
                - text: Export CSV
              - button "Export PDF" [ref=e203]:
                - img
                - text: Export PDF
            - generic [ref=e204]:
              - note [ref=e205]: CONFIDENTIAL — contains full trust bank and investment account numbers. Share only with the firm's trust auditor.
              - generic [ref=e206]:
                - generic [ref=e208]:
                  - paragraph [ref=e209]: Section Count
                  - paragraph [ref=e210]: "8"
                - generic [ref=e212]:
                  - paragraph [ref=e213]: Financial Year Start
                  - paragraph [ref=e214]: 01 Dec 2025
                - generic [ref=e216]:
                  - paragraph [ref=e217]: Financial Year End
                  - paragraph [ref=e218]: 30 Nov 2026
                - generic [ref=e220]:
                  - paragraph [ref=e221]: Total Trust Balance At Year End
                  - paragraph [ref=e222]: R 20 095,00
                - generic [ref=e224]:
                  - paragraph [ref=e225]: Scope Note
                  - paragraph [ref=e226]: Trust cash, estates and other trust assets are not recorded in Kazi and are not included in this comparison.
              - generic [ref=e228]:
                - table [ref=e230]:
                  - rowgroup [ref=e231]:
                    - row "Section Item Amount" [ref=e232]:
                      - columnheader "Section" [ref=e233]
                      - columnheader "Item" [ref=e234]
                      - columnheader "Amount" [ref=e235]
                  - rowgroup [ref=e236]:
                    - row "Trust Receipts & Payments 2026-11-16 · INV-D92B06FF · Khumalo Holdings (Investment capital received) — Section 86(4) investment R 20 000,00" [ref=e237]:
                      - cell "Trust Receipts & Payments" [ref=e238]
                      - cell "2026-11-16 · INV-D92B06FF · Khumalo Holdings (Investment capital received) — Section 86(4) investment" [ref=e239]
                      - cell "R 20 000,00" [ref=e240]
                    - row "Trust Receipts & Payments 2026-11-30 · STMT-2-20261130 · Khumalo Holdings (Section 86(4) investment interest) — Section 86(4) investment R 95,00" [ref=e241]:
                      - cell "Trust Receipts & Payments" [ref=e242]
                      - cell "2026-11-30 · STMT-2-20261130 · Khumalo Holdings (Section 86(4) investment interest) — Section 86(4) investment" [ref=e243]
                      - cell "R 95,00" [ref=e244]
                    - row "Trust Receipts & Payments Total R 20 095,00" [ref=e245]:
                      - cell "Trust Receipts & Payments" [ref=e246]
                      - cell "Total" [ref=e247]
                      - cell "R 20 095,00" [ref=e248]
                    - row "Trust creditors (Rule 54.15) Khumalo Holdings R 20 095,00" [ref=e249]:
                      - cell "Trust creditors (Rule 54.15)" [ref=e250]
                      - cell "Khumalo Holdings" [ref=e251]
                      - cell "R 20 095,00" [ref=e252]
                    - row "Trust creditors (Rule 54.15) Legal Practitioners' Fidelity Fund — interest and charges R 0,00" [ref=e253]:
                      - cell "Trust creditors (Rule 54.15)" [ref=e254]
                      - cell "Legal Practitioners' Fidelity Fund — interest and charges" [ref=e255]
                      - cell "R 0,00" [ref=e256]
                    - row "Trust creditors (Rule 54.15) Total R 20 095,00" [ref=e257]:
                      - cell "Trust creditors (Rule 54.15)" [ref=e258]
                      - cell "Total" [ref=e259]
                      - cell "R 20 095,00" [ref=e260]
                    - row "Trust Reconciliation Bank balance per statement R 20 095,00" [ref=e261]:
                      - cell "Trust Reconciliation" [ref=e262]
                      - cell "Bank balance per statement" [ref=e263]
                      - cell "R 20 095,00" [ref=e264]
                    - 'row "Trust Reconciliation Add: outstanding deposits R 0,00" [ref=e265]':
                      - cell "Trust Reconciliation" [ref=e266]
                      - 'cell "Add: outstanding deposits" [ref=e267]'
                      - cell "R 0,00" [ref=e268]
                    - 'row "Trust Reconciliation Less: outstanding payments R 0,00" [ref=e269]':
                      - cell "Trust Reconciliation" [ref=e270]
                      - 'cell "Less: outstanding payments" [ref=e271]'
                      - cell "R 0,00" [ref=e272]
                    - row "Trust Reconciliation Adjusted bank balance R 20 095,00" [ref=e273]:
                      - cell "Trust Reconciliation" [ref=e274]
                      - cell "Adjusted bank balance" [ref=e275]
                      - cell "R 20 095,00" [ref=e276]
                    - row "Trust Reconciliation Cashbook balance R 20 095,00" [ref=e277]:
                      - cell "Trust Reconciliation" [ref=e278]
                      - cell "Cashbook balance" [ref=e279]
                      - cell "R 20 095,00" [ref=e280]
                    - row "Trust Reconciliation Difference (adjusted bank – cashbook) R 0,00" [ref=e281]:
                      - cell "Trust Reconciliation" [ref=e282]
                      - cell "Difference (adjusted bank – cashbook)" [ref=e283]
                      - cell "R 0,00" [ref=e284]
                    - row "Trust Reconciliation Client ledgers R 0,00" [ref=e285]:
                      - cell "Trust Reconciliation" [ref=e286]
                      - cell "Client ledgers" [ref=e287]
                      - cell "R 0,00" [ref=e288]
                    - row "Trust Reconciliation Section 86(4) investment creditors R 20 095,00" [ref=e289]:
                      - cell "Trust Reconciliation" [ref=e290]
                      - cell "Section 86(4) investment creditors" [ref=e291]
                      - cell "R 20 095,00" [ref=e292]
                    - row "Trust Reconciliation Legal Practitioners' Fidelity Fund — interest and charges R 0,00" [ref=e293]:
                      - cell "Trust Reconciliation" [ref=e294]
                      - cell "Legal Practitioners' Fidelity Fund — interest and charges" [ref=e295]
                      - cell "R 0,00" [ref=e296]
                    - row "Trust Reconciliation Unidentified deposits R 0,00" [ref=e297]:
                      - cell "Trust Reconciliation" [ref=e298]
                      - cell "Unidentified deposits" [ref=e299]
                      - cell "R 0,00" [ref=e300]
                    - row "Trust Reconciliation Section 86(3) placements (inter-account) R 0,00" [ref=e301]:
                      - cell "Trust Reconciliation" [ref=e302]
                      - cell "Section 86(3) placements (inter-account)" [ref=e303]
                      - cell "R 0,00" [ref=e304]
                    - row "Trust Reconciliation Trust creditors total R 20 095,00" [ref=e305]:
                      - cell "Trust Reconciliation" [ref=e306]
                      - cell "Trust creditors total" [ref=e307]
                      - cell "R 20 095,00" [ref=e308]
                    - row "Trust Reconciliation Difference (adjusted bank – trust creditors) R 0,00" [ref=e309]:
                      - cell "Trust Reconciliation" [ref=e310]
                      - cell "Difference (adjusted bank – trust creditors)" [ref=e311]
                      - cell "R 0,00" [ref=e312]
                    - row "Trust Reconciliation Difference (cashbook – trust creditors) R 0,00" [ref=e313]:
                      - cell "Trust Reconciliation" [ref=e314]
                      - cell "Difference (cashbook – trust creditors)" [ref=e315]
                      - cell "R 0,00" [ref=e316]
                    - row "Section 86(4) Investments (Client Instruction) Khumalo Holdings · Standard Bank 62000000002 R 20 095,00" [ref=e317]:
                      - cell "Section 86(4) Investments (Client Instruction)" [ref=e318]
                      - cell "Khumalo Holdings · Standard Bank 62000000002" [ref=e319]
                      - cell "R 20 095,00" [ref=e320]
                    - row "Section 86(4) Investments (Client Instruction) Total R 20 095,00" [ref=e321]:
                      - cell "Section 86(4) Investments (Client Instruction)" [ref=e322]
                      - cell "Total" [ref=e323]
                      - cell "R 20 095,00" [ref=e324]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — Fund ledger brought forward R 0,00" [ref=e325]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e326]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — Fund ledger brought forward" [ref=e327]
                      - cell "R 0,00" [ref=e328]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — gross interest earned (in the cashbook) R 100,00" [ref=e329]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e330]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — gross interest earned (in the cashbook)" [ref=e331]
                      - cell "R 100,00" [ref=e332]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — gross interest earned (at source, memo) R 0,00" [ref=e333]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e334]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — gross interest earned (at source, memo)" [ref=e335]
                      - cell "R 0,00" [ref=e336]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — client's share (section 86(4)) R 95,00" [ref=e337]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e338]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — client's share (section 86(4))" [ref=e339]
                      - cell "R 95,00" [ref=e340]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — Fund's 5% credited to the account R 0,00" [ref=e341]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e342]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — Fund's 5% credited to the account" [ref=e343]
                      - cell "R 0,00" [ref=e344]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — Fund's 5% paid at source R 5,00" [ref=e345]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e346]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — Fund's 5% paid at source" [ref=e347]
                      - cell "R 5,00" [ref=e348]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — gross charges levied (in the cashbook) R 0,00" [ref=e349]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e350]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — gross charges levied (in the cashbook)" [ref=e351]
                      - cell "R 0,00" [ref=e352]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — of which recoverable from the business account R 0,00" [ref=e353]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e354]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — of which recoverable from the business account" [ref=e355]
                      - cell "R 0,00" [ref=e356]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — of which VAT R 0,00" [ref=e357]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e358]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — of which VAT" [ref=e359]
                      - cell "R 0,00" [ref=e360]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — gross charges levied (at source, memo) R 0,00" [ref=e361]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e362]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — gross charges levied (at source, memo)" [ref=e363]
                      - cell "R 0,00" [ref=e364]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — VAT in charges at source (memo) R 0,00" [ref=e365]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e366]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — VAT in charges at source (memo)" [ref=e367]
                      - cell "R 0,00" [ref=e368]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — charges refunded R 0,00" [ref=e369]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e370]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — charges refunded" [ref=e371]
                      - cell "R 0,00" [ref=e372]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — paid to the Fund R 0,00" [ref=e373]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e374]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — paid to the Fund" [ref=e375]
                      - cell "R 0,00" [ref=e376]
                    - row "Interest and charges schedule (Rule 54.28) Section 86(4) investment — Khumalo · 62000000002 — Fund ledger carried forward R 0,00" [ref=e377]:
                      - cell "Interest and charges schedule (Rule 54.28)" [ref=e378]
                      - cell "Section 86(4) investment — Khumalo · 62000000002 — Fund ledger carried forward" [ref=e379]
                      - cell "R 0,00" [ref=e380]
                - generic [ref=e381]:
                  - paragraph [ref=e382]: Page 1 of 1
                  - generic [ref=e383]:
                    - button "Previous" [disabled]:
                      - img
                      - text: Previous
                    - button "Next" [disabled]:
                      - text: Next
                      - img
  - generic [ref=e384]:
    - heading "Command Palette" [level=2] [ref=e385]
    - paragraph [ref=e386]: Search pages and settings
  - region "Notifications alt+T"
  - alert [ref=e387]
```

# Test source

```ts
  1840 |     const g = await pack(G);
  1841 |     expect(amount(g, CREDITORS, NDLOVU.client)).toMatch(randExact(FIG.list.ndlovu.general));
  1842 |     expect(amount(g, CREDITORS, KHUMALO.client)).toMatch(randExact(FIG.list.khumalo.general));
  1843 |     expect(amount(g, CREDITORS, FUND_LINE)).toMatch(randExact(FIG.list.fund));
  1844 |     expect(amount(g, CREDITORS, `ACB CREDIT UNKNOWN · received ${M.words(22)}`)).toMatch(
  1845 |       randExact(FIG.list.unidentified)
  1846 |     );
  1847 |     expect(amount(g, CREDITORS, "Total")).toMatch(randExact(FIG.g.trustCreditors));
  1848 |     // Investments on the books at the year end (the register lists G's placements)
  1849 |     expect(amount(g, S86_4, `${KHUMALO.client} · ${BANK} ${IB.number}`)).toMatch(
  1850 |       randExact(FIG.list.trustInvestment)
  1851 |     );
  1852 |     expect(amount(g, S86_4, "Total")).toMatch(randExact(FIG.list.trustInvestment));
  1853 |     // The schedule rows name the account in full, "{name} · {number} — …" (FU-95-7d)
  1854 |     expect(amount(g, SCHEDULE, `${G_FULL} — Fund ledger brought forward`)).toMatch(
  1855 |       randExact("0,00")
  1856 |     );
  1857 |     expect(amount(g, SCHEDULE, `${G_FULL} — gross interest earned (in the cashbook)`)).toMatch(
  1858 |       randExact(s.g.grossInterest)
  1859 |     );
  1860 |     expect(amount(g, SCHEDULE, `${G_FULL} — gross charges levied (in the cashbook)`)).toMatch(
  1861 |       randExact(s.totalGrossCharges)
  1862 |     );
  1863 |     expect(
  1864 |       amount(g, SCHEDULE, `${G_FULL} — of which recoverable from the business account`)
  1865 |     ).toMatch(randExact(s.g.recoverable));
  1866 |     expect(amount(g, SCHEDULE, `${G_FULL} — of which VAT`)).toMatch(randExact(s.g.vat));
  1867 |     expect(amount(g, SCHEDULE, `${G_FULL} — charges refunded`)).toMatch(randExact(s.g.refunded));
  1868 |     expect(amount(g, SCHEDULE, `${G_FULL} — paid to the Fund`)).toMatch(randExact(s.g.paidToFund));
  1869 |     expect(amount(g, SCHEDULE, `${G_FULL} — Fund ledger carried forward`)).toMatch(
  1870 |       randExact("0,00")
  1871 |     );
  1872 |     expect(sweep(g, CSV_NAMES.g, need("sweepLineG"))).toMatch(randExact(FIG.sweeps.g));
  1873 |     await evidenceShot(alice, "step-18-section-35-g");
  1874 | 
  1875 |     // I-A
  1876 |     const iA = await pack(IA.name);
  1877 |     expect(amount(iA, SCHEDULE, `${IA_FULL} — gross interest earned (in the cashbook)`)).toMatch(
  1878 |       randExact(s.iA.grossInterest)
  1879 |     );
  1880 |     expect(amount(iA, SCHEDULE, `${IA_FULL} — client's share (section 86(4))`)).toMatch(
  1881 |       randExact(s.iA.client)
  1882 |     );
  1883 |     expect(amount(iA, SCHEDULE, `${IA_FULL} — Fund's 5% credited to the account`)).toMatch(
  1884 |       randExact(s.iA.fundCredited)
  1885 |     );
  1886 |     expect(amount(iA, SCHEDULE, `${IA_FULL} — paid to the Fund`)).toMatch(
  1887 |       randExact(s.iA.paidToFund)
  1888 |     );
  1889 |     expect(amount(iA, SCHEDULE, `${IA_FULL} — Fund ledger carried forward`)).toMatch(
  1890 |       randExact("0,00")
  1891 |     );
  1892 |     expect(sweep(iA, CSV_NAMES.iA, need("sweepLineIA"))).toMatch(randExact(FIG.sweeps.iA));
  1893 | 
  1894 |     // I-B
  1895 |     const iB = await pack(IB.name);
  1896 |     expect(amount(iB, CREDITORS, KHUMALO.client)).toMatch(randExact(FIG.list.khumalo.invested));
  1897 |     expect(amount(iB, S86_4, `${KHUMALO.client} · ${BANK} ${IB.number}`)).toMatch(
  1898 |       randExact(FIG.list.trustInvestment)
  1899 |     );
  1900 |     expect(amount(iB, SCHEDULE, `${IB_FULL} — gross interest earned (in the cashbook)`)).toMatch(
  1901 |       randExact(s.iB.grossInterest)
  1902 |     );
  1903 |     expect(amount(iB, SCHEDULE, `${IB_FULL} — client's share (section 86(4))`)).toMatch(
  1904 |       randExact(s.iB.client)
  1905 |     );
  1906 |     expect(amount(iB, SCHEDULE, `${IB_FULL} — Fund's 5% paid at source`)).toMatch(
  1907 |       randExact(s.iB.fundPaidAtSource)
  1908 |     );
  1909 |   });
  1910 | 
  1911 |   // ── 652.30 Steps 19–20 — portal and dashboard ─────────────────────────────────────────────
  1912 |   test("19 · portal: Ndlovu sees R 380,00 s86(4) interest only; Khumalo R 95,00, R 31 000,00 + R 20 095,00 = R 51 095,00; neither sees R 1 234,56", async ({
  1913 |     browser,
  1914 |   }, testInfo) => {
  1915 |     test.setTimeout(240_000);
  1916 |     const origin = portalBaseUrl(); // D-3: unset = this step FAILS (never skipped)
  1917 |     const open = async (email: string, matterId: string) => {
  1918 |       const context = await browser.newContext({
  1919 |         viewport: { width: 1280, height: 900 },
  1920 |         timezoneId: testInfo.project.use.timezoneId,
  1921 |       });
  1922 |       const page = await context.newPage();
  1923 |       await portalLogin(page, email); // one login per contact (magic-link cap)
  1924 |       await page.goto(`${origin}/trust/${matterId}`);
  1925 |       return { context, page };
  1926 |     };
  1927 |     const interestRows = (page: Page) =>
  1928 |       page
  1929 |         .locator('table[aria-label="Trust transactions"] tbody tr')
  1930 |         .filter({ has: page.locator("td:nth-child(2)", { hasText: /interest/i }) });
  1931 | 
  1932 |     // Ndlovu: everything withdrawn — R 69 380,00 held, no invested breakdown
  1933 |     const ndlovu = await open(NDLOVU.email, need("m1"));
  1934 |     await expect(async () => {
  1935 |       await ndlovu.page.reload();
  1936 |       await expect(ndlovu.page.getByLabel("Current balance")).toHaveText(
  1937 |         randExact(FIG.portal.ndlovuHeld),
  1938 |         { timeout: 10_000 }
  1939 |       );
> 1940 |     }).toPass({ timeout: 90_000 });
       |        ^ Error: expect(locator).toHaveText(expected) failed
  1941 |     await expect(interestRows(ndlovu.page)).toHaveCount(1);
  1942 |     await expect(interestRows(ndlovu.page).locator("td").nth(1)).toHaveText(
  1943 |       "Section 86(4) investment interest"
  1944 |     );
  1945 |     await expect(interestRows(ndlovu.page).locator("td").nth(3)).toHaveText(
  1946 |       randExact(FIG.portal.ndlovuInterest)
  1947 |     );
  1948 |     await expect(ndlovu.page.locator("body")).not.toContainText(randIn(FIG.portal.hidden));
  1949 |     await evidenceShot(ndlovu.page, "step-19-portal-ndlovu");
  1950 |     await ndlovu.context.close();
  1951 | 
  1952 |     // Khumalo (D-4 labels): "Held in trust" R 51 095,00 = R 31 000,00 in the firm's trust account
  1953 |     // + R 20 095,00 invested on her instruction; s86(4) interest R 95,00
  1954 |     const khumalo = await open(KHUMALO.email, need("m2"));
  1955 |     await expect(async () => {
  1956 |       await khumalo.page.reload();
  1957 |       await expect(khumalo.page.getByLabel("Current balance")).toHaveText(
  1958 |         randExact(FIG.portal.khumaloHeld),
  1959 |         { timeout: 10_000 }
  1960 |       );
  1961 |     }).toPass({ timeout: 90_000 });
  1962 |     await expect(khumalo.page.getByText("Held in trust", { exact: true })).toBeVisible();
  1963 |     // The balance card's breakdown (portal/components/trust/balance-card.tsx), no test ids
  1964 |     const main = khumalo.page.locator("body");
  1965 |     await expect(ddFor(main, "In the firm's trust account")).toHaveText(
  1966 |       randExact(FIG.portal.khumaloGeneral)
  1967 |     );
  1968 |     await expect(ddFor(main, "Invested on your instruction (section 86(4))")).toHaveText(
  1969 |       randExact(FIG.portal.khumaloInvested)
  1970 |     );
  1971 |     await expect(interestRows(khumalo.page)).toHaveCount(1);
  1972 |     await expect(interestRows(khumalo.page).locator("td").nth(1)).toHaveText(
  1973 |       "Section 86(4) investment interest"
  1974 |     );
  1975 |     await expect(interestRows(khumalo.page).locator("td").nth(3)).toHaveText(
  1976 |       randExact(FIG.portal.khumaloInterest)
  1977 |     );
  1978 |     // The allocation (#24) with the original receipt date in its description
  1979 |     const allocation = khumalo.page
  1980 |       .locator('table[aria-label="Trust transactions"] tbody tr')
  1981 |       .filter({ hasText: "Deposit identified and allocated" });
  1982 |     await expect(allocation).toHaveCount(1);
  1983 |     await expect(allocation.locator("td").nth(2)).toHaveText(
  1984 |       `Deposit received ${M.words(20)} — CASH DEPOSIT BRANCH 0045`
  1985 |     );
  1986 |     await expect(allocation.locator("td").nth(3)).toHaveText(randExact(FIG.allocation));
  1987 |     await expect(khumalo.page.locator("body")).not.toContainText(randIn(FIG.portal.hidden));
  1988 |     await evidenceShot(khumalo.page, "step-19-portal-khumalo");
  1989 |     await khumalo.context.close();
  1990 |   });
  1991 | 
  1992 |   test('20 · trust dashboard: integrity card "Books balance" firm-wide; flags: none', async () => {
  1993 |     test.setTimeout(120_000);
  1994 |     await alice.goto(`${BASE}/trust-accounting`);
  1995 |     const card = alice.getByTestId("trust-integrity-card");
  1996 |     await expect(card).toBeVisible({ timeout: 30_000 });
  1997 |     await expect(card).toContainText("all trust accounts");
  1998 |     await expect(card.getByTestId("integrity-books-balance")).toHaveText("Books balance");
  1999 |     await expect(card.getByTestId("integrity-no-flags")).toBeVisible();
  2000 |     await expect(card.getByTestId("integrity-flags")).toHaveCount(0);
  2001 |     await evidenceShot(alice, "step-20-dashboard");
  2002 |   });
  2003 | 
  2004 |   // ── 652.31 Step 21 — database check (read-only) and evidence ──────────────────────────────
  2005 |   test("21 · psql (read-only): per account Σ cashbook_effect = Σ ledger_effect to the 31st; the three locked lists hold the totals", async () => {
  2006 |     test.setTimeout(180_000);
  2007 |     const { effects, lists } = runPsqlCheck(M.d(31)); // writes psql-output.txt
  2008 | 
  2009 |     const expected: Record<string, string> = {
  2010 |       [G]: FIG.g.cashbook,
  2011 |       [IA.name]: "0,00",
  2012 |       [IB.name]: FIG.iB.cashbook,
  2013 |     };
  2014 |     expect(effects.map((e) => e.account).sort()).toEqual(Object.keys(expected).sort());
  2015 |     for (const e of effects) {
  2016 |       expect(dbCents(e.cashbook), `${e.account} cashbook`).toBe(cents(expected[e.account]));
  2017 |       expect(dbCents(e.ledgers), `${e.account} Σ ledger effects`).toBe(dbCents(e.cashbook));
  2018 |       expect(dbCents(e.diff), `${e.account} difference`).toBe(0);
  2019 |     }
  2020 | 
  2021 |     expect(lists.map((l) => l.account).sort()).toEqual(Object.keys(expected).sort());
  2022 |     const list = (account: string) => lists.find((l) => l.account === account)!;
  2023 |     for (const l of lists) {
  2024 |       expect(l.periodEnd, `${l.account} list period end`).toBe(M.d(31));
  2025 |       expect(dbCents(l.difference), `${l.account} list difference`).toBe(0);
  2026 |       expect(dbCents(l.interAccount), `${l.account} inter-account`).toBe(0);
  2027 |       expect(dbCents(l.outstandingDeposits), `${l.account} outstanding deposits`).toBe(0);
  2028 |     }
  2029 |     const g = list(G);
  2030 |     expect(dbCents(g.bank)).toBe(cents(FIG.g.bank));
  2031 |     expect(dbCents(g.outstandingPayments)).toBe(cents(FIG.g.outstandingPayments));
  2032 |     expect(dbCents(g.adjustedBank)).toBe(cents(FIG.g.adjustedBank));
  2033 |     expect(dbCents(g.cashbook)).toBe(cents(FIG.g.cashbook));
  2034 |     expect(dbCents(g.clientLedgers)).toBe(cents(FIG.g.clientLedgers));
  2035 |     expect(dbCents(g.investmentCreditors)).toBe(0);
  2036 |     expect(dbCents(g.fund)).toBe(cents(FIG.g.fund));
  2037 |     expect(dbCents(g.unidentified)).toBe(cents(FIG.g.unidentified));
  2038 |     expect(dbCents(g.creditorTotal)).toBe(cents(FIG.g.trustCreditors));
  2039 |     const iA = list(IA.name);
  2040 |     for (const value of [
```