<div align="center">
  <img src="app/src/main/ic_launcher-playstore.png" width="88" alt="Denaro app icon">
  <h1>Denaro</h1>
  <p>Private, offline-first personal finance for Android.</p>
</div>

<p align="center">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2Frfmariano%2Fdenaro"><img src="docs/assets/readme/get-it-on-obtainium.png" height="60" alt="Get it on Obtainium"></a>
  <a href="https://f-droid.org/it/packages/it.rfmariano.denaro/"><img src="docs/assets/readme/get-it-on-fdroid.png" height="60" alt="Get it on F-Droid"></a>
  <a href="https://play.google.com/store/apps/details?id=it.rfmariano.denaro"><img src="docs/assets/readme/get-it-on-google-play.png" height="60" alt="Get it on Google Play"></a>
</p>

<table>
  <tr>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/assets/readme/home-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/assets/readme/home-light.png">
        <img src="docs/assets/readme/home-light.png" alt="Denaro monthly dashboard" width="100%">
      </picture>
      <br>
      <b>Monthly dashboard</b><br>
      <sub>Balances, monthly summary, and budgets</sub>
    </td>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/assets/readme/insights-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/assets/readme/insights-light.png">
        <img src="docs/assets/readme/insights-light.png" alt="Denaro six-month cash flow trends and category breakdown" width="100%">
      </picture>
      <br>
      <b>Trends &amp; breakdown</b><br>
      <sub>Six-month cash flow chart and category shares</sub>
    </td>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/assets/readme/accounts-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/assets/readme/accounts-light.png">
        <img src="docs/assets/readme/accounts-light.png" alt="Denaro accounts and savings" width="100%">
      </picture>
      <br>
      <b>Accounts &amp; savings</b><br>
      <sub>Multiple accounts, currencies, and savings goals</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/assets/readme/activity-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/assets/readme/activity-light.png">
        <img src="docs/assets/readme/activity-light.png" alt="Denaro activity list with filters" width="100%">
      </picture>
      <br>
      <b>Activity</b><br>
      <sub>Filter income, expenses, transfers, and adjustments</sub>
    </td>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/assets/readme/search-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/assets/readme/search-light.png">
        <img src="docs/assets/readme/search-light.png" alt="Denaro fuzzy transaction search" width="100%">
      </picture>
      <br>
      <b>Fuzzy search</b><br>
      <sub>Find transactions across descriptions, accounts, and categories</sub>
    </td>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="docs/assets/readme/debts-dark.png">
        <source media="(prefers-color-scheme: light)" srcset="docs/assets/readme/debts-light.png">
        <img src="docs/assets/readme/debts-light.png" alt="Denaro debts and credits tracking" width="100%">
      </picture>
      <br>
      <b>Debts &amp; credits</b><br>
      <sub>Counterparties, due dates, and partial repayments</sub>
    </td>
  </tr>
</table>

Denaro keeps accounts, income, expenses, transfers, debts, credits, and recurring activity together. Monthly trends and customizable categories make it easier to understand where money goes, while the encrypted local database keeps financial data on the device.

## Highlights

- Multiple accounts, currencies, transfers, and recurring transactions
- Debts and credits with counterparties, due dates, and partial repayments
- Monthly cash-flow trends, category breakdowns, and activity filters
- Custom categories, hidden balances, light and dark themes
- No account required and no network permission

## Development

Install JDK 21, then build the debug APK with `./gradlew :app:assembleDebug`.
Debug builds also provide an isolated demo mode under Settings, with realistic
data regenerated whenever it is activated.

## License

See [LICENSE](LICENSE).
