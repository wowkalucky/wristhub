# 0.25 «Оселі» on facts — Implementation Plan
> REQUIRED SUB-SKILL: superpowers:executing-plans. **Spec:** `docs/superpowers/specs/2026-12-28-oseli-facts-design.md`
**Test:** `(cd hub && ./gradlew -q --no-watch-fs :core:test)`. Fictional data only.

## Review Focus
1. A type with legacy charges and new facts: legacy months before the first fact count once, none after.
2. Migration run twice changes nothing.
3. A charge paired as part of a «разом за місяць» group is not migrated.
4. Yearly type extrapolated «як торік» from a fact in its month.
5. A home with `until` in the past is out of «Статки» but its history stays in «Оселі».

### Task 1: Model + counted view — `Charge.date/opId/pay`, `CType.expect`, `Oseli.factsOn`; `OFacts.counted`, `isFact`; Analysis uses counted. Tests: `FactsTest`.
### Task 2: Sources + Expected — `KSources.oseli` facts only (ref `oseli:<id>`, day, pay); legacy/groups out; Expected `entered` from counted facts. Tests: SourcesTest, ExpectedTest.
### Task 3: Forecast — PLAN / EXTRAPOLATE / NONE, no tariffs/meters. Tests: ForecastTest rewritten.
### Task 4: Migration + attach — `OMigrate.facts(o, k, pairing)`; `OFacts.attach(o, k, op, typeId, id)`; `OFacts.suggest(o, op)`; `OFacts.candidates(o, k, pairing)`. PlanMove.toOseli paid due → fact with opId. Tests.
### Task 5: Calendar, wealth — no read events; homes past until out of «Статки». Tests.
### Task 6: App — «З Кошелів» list, «+ Оплата» form, legacy read-only, type form (Запланувати/Екстраполювати, no meters/tariffs/usd), type screen without yoy, migration on load, changelog.
### Task 7: Final review, release (owner's go).
