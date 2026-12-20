# AetherItemLib

Standalone dynamic item library for the **AetherTeam** Minecraft ecosystem (Paper 1.20.4–1.21.8, Kotlin 2.1 / Java 21).

Design inspired by [17Artist/Overture](https://github.com/17Artist/Overture):
- Separated `displays/` templates (`{var}`, `percent()`, `bar()`, `<namespace:key>` render entries)
- Hierarchical `items/<group>/__group__.yml` inheritance
- Namespaced `ItemComponentCodec` (`components:`) for `AetherRPG`, `AetherEngine`, and third-party plugins
- Open `StatId` / `DamageTag`, concise `StatExpressionParser`, and weighted `AffixRoller`
- Structured `ReloadReport` & atomic reload snapshot protection

## Commands
- `/aetheritem (/ai) list` — list loaded item IDs
- `/aetheritem (/ai) give <player> <itemId> [common|rare|epic|legendary]` — give rolled item
- `/aetheritem (/ai) reload` — reload `displays/`, `items/`, `registry/` with diagnostics

## Build
```bash
./gradlew :item-core:test build packagePluginJar
```
