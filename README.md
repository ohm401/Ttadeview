# TradeView

Mini TradingView mobile, en Android natif (Kotlin), avec en plus un **carnet d'ordre de Niveau 3 (market-by-order)**.

## Fonctionnalités

- **Chandeliers temps réel** (bougies + volume) sur Canvas Android, données WebSocket Binance (`@kline`).
- **Sélecteur d'unités de temps** : 1m, 5m, 15m, 1h, 4h, 1d (500 bougies via REST, mises à jour en direct).
- **Changement de paire** : liste des 60 premières paires USDT affichée.
- **Carnet d'ordre Niveau 2** : échelle de prix agrégée (prix, quantité, nombre d'ordres par niveau).
- **Carnet d'ordre Niveau 3** : vue market-by-order, chaque ordre individuel affiché avec son identifiant, son prix et sa quantité. Moteur L3 complet (`OrderBookEngine`) : snapshot + deltas incrémentaux, insertion/modification/annulation par ordre.

## Note sur le Niveau 3

Les vrais flux MBO (par ordre) existent sur NASDAQ TotalView, Coinbase ITCH, Bybit MBO, etc. Binance ne publie publiquement que des deltas agrégés (Niveau 2). Le moteur `OrderBookEngine` reproduit donc la granularité par ordre à partir des deltas Binance (identifiants pseudo-ordres stables par niveau de prix) ; pour une vraie bourse MBO, il suffit d'appeler `onSnapshot`/`onDelta` avec les identifiants d'ordres réels, l'API du moteur reste identique.

## Compilation

```bash
gradle assembleDebug
```

ou directement via GitHub Actions : le workflow construit l'APK et le publie en artefact téléchargeable.

## Structure

```
app/src/main/java/com/tradeview/app/
  MainActivity.kt           UI principale (graphique + carnet)
  data/BinanceClient.kt     REST + WebSocket Binance
  market/OrderBookEngine.kt Moteur de carnet Niveau 3
  model/Models.kt           Bougie, ordre, niveaux, ticker
  ui/CandleChartView.kt     Graphique en chandeliers
```
