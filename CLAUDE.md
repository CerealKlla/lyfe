# Lyfe

Player-centric RPG progression mod for a modular Minecraft project (Minecraft Java Edition). Part of the same suite as Cartographyr — owns the player (skills, XP, levels, subjective world knowledge); Cartographyr owns objective world truths. Lyfe treats Cartographyr as an optional soft dependency: most skills work standalone, but Cartographyr-requiring skills (named after that dependency, e.g. the "Cartographyr" skill) are entirely absent from the skill tree when Cartographyr isn't loaded.

## Context directory — read this first

`context/` is a **separate private repo** (https://github.com/CerealKlla/lyfe-context), not part of this one — it's listed in `.gitignore` here and must never be committed to this repo. It's cloned as a subdirectory at `context/` for local convenience. If this directory is missing (e.g. a fresh clone of just this repo), restore it with:

```
git clone https://github.com/CerealKlla/lyfe-context.git context
```

- `context/design-document.md` — the authoritative design spec. Start here for anything about intended shape or scope.
- `context/decisions.md` — dated log of decisions made during implementation that extend or override the design document, with rationale.
- `context/classes/` — one short markdown file per implemented class: public surface, key state, collaborators. Read the relevant file here before opening the actual source, and before editing a class update its file to match.

**Keep this system current as you work:**
- When a design decision is made that conflicts with or is absent from design-document.md, update design-document.md directly and add a dated entry to decisions.md explaining the change.
- When a class is added or its public surface changes, add or update its file in `context/classes/`.
- Don't let source and these docs drift — treat updating them as part of finishing the change, not optional cleanup.
- `context/` has its own git history, independent of this repo's commits. Commit and push changes there separately (`git -C context add . && git -C context commit -m "..." && git -C context push`) — editing the files alone doesn't back them up.

## Status

Project scaffolded (NeoForge 26.1.2.109 / JDK 25, mirroring Cartographyr's toolchain exactly). `neoforge.mods.toml` declares Cartographyr as an optional soft dependency per Section 8 (no `versionRange` field — an empty string there is an invalid range that makes FML reject an installed Cartographyr outright, not "accept any version"; confirmed via a failed boot test, 2026-09-24).

**Phase 1 (Core Skill Data Model) implemented, 2026-09-24** — see [context/decisions.md](context/decisions.md):
- `.skill` package: `SkillId`, `SkillCategory`, `EffectType`, `SkillEffect`, `XpCurve`, `SkillDefinition`, `SkillRegistry` (in-memory, soft-dependency-aware `available()` filtering for Section 8).
- `.data.PlayerSkills` — per-player XP, persisted via NeoForge's Data Attachment API, schema-versioned `MapCodec`.
- `.registration.ModAttachments` — the `DeferredRegister<AttachmentType<?>>`.
- `.api.Lyfe` — the stable public facade (`getXp`/`addXp`/`getLevel`/`getAvailableSkills`), mirrors Cartographyr's `Cartography` facade pattern.
- Lumberjack and Miner registered as `SkillDefinition`s (id/category/curve) with an intentionally empty effects list — the Section 6 tool-tier gates are Phase 2 work (need real vanilla `Tiers` mapping + block-break event hooks), not invented ahead of that.
- 12 unit tests (XP curve math, effect stacking, registry filtering, attachment codec round-trip). Boot-smoke-tested via `runServer` with both Cartographyr and Lyfe loaded.

**Phase 2 (Lumberjack & Miner) implemented 2026-09-24, minus tool-tier gating** — see [context/decisions.md](context/decisions.md):
- New `.gathering` package: `GatheringSkill` (block -> Lumberjack/Miner via `BlockTags.LOGS`/NeoForge's `Tags.Blocks.ORES`), `WholeStructureClear` (pure flood-fill, needs a live level so not unit-tested — same limitation as Cartographyr's `NaturalRegionDiscovery`), `GatheringListener` (the event wiring: `BlockDropsEvent` for XP/bonus-yield/whole-structure-clear, `PlayerEvent.BreakSpeed` for speed scaling).
- `PLAYER_SKILLS` attachment now also syncs to the client (`ModAttachments`) — needed because `Player#getDestroySpeed` runs both sides.
- **Tool-tier gating (Section 7) is deliberately NOT implemented** — deferred until the crafting overhaul (Section 10) has a concrete tool-tier design to gate against; `EffectType.TOOL_TIER_GATE` carries a doc comment explaining this so it doesn't read as an oversight.
- **Anti-farming (added 2026-09-24, surfaced by playtesting)**: `PlacedGatheringBlocks` tracks exact positions of player-placed logs/ores; breaking one still drops the item normally but grants no XP/bonus-yield/whole-structure-chance. Placed blocks are also immovable by pistons (scoped to tracked positions only, not a blanket rule) to close the piston-laundering variant.
- Boot-smoke-tested via `runServer` with both mods loaded, clean.

**`.location` package added 2026-09-24** (see [context/decisions.md](context/decisions.md)) — the persistent "Location: <name>" HUD overlay, moved here from Cartographyr at the user's request: a location readout is player knowledge/belief, not world truth, so it belongs in Lyfe. `LocationTracker` (tick-based detection/debounce, ported from Cartographyr's old code) reads Cartographyr's public `Cartography` API only; `LocationPayload`/`ClientLocationState`/`LocationOverlay` handle the sync+display, with a mostly-solid dark background per request. **First real compile-time dependency on Cartographyr's Java API** — `compileOnly files("../Cartographyr/build/libs/...")` in `build.gradle`, kept off the runtime classpath; actual optionality enforced by only constructing/registering `LocationTracker` behind `ModList.get().isLoaded("cartographyr")` in `LyfeMod`. Verified boot-clean both with and without Cartographyr present. Still an honest simplification — mirrors Cartographyr's live truth on a timer, not yet gated by/recorded into a real persisted player-knowledge store (Section 9.3, still just a design-doc table, no code yet).

**Section 10 (Survivalist & Cook) designed and implemented 2026-09-24** (Phase 2.5) — see [context/decisions.md](context/decisions.md). New `.hunger` package, built as a direct port of vanilla's own `FoodData#tick` (found in the decompiled source, not assumed): `PlayerHunger` holds true hunger/saturation; `HungerListener` pins vanilla's real food level to a constant `17` every tick (between the sprint and regen thresholds, below the "still hungry" cutoff so real eating still works), mirrors real point-losses 1:1 (absolute, not scaled) onto the true number, and replicates vanilla's exact regen tiers/starvation/sprint-lock against that true number using vanilla's own fixed constants — except the fast-regen "are you full" check, which is deliberately relative to the player's own grown max, not a fixed 20 (a judgment call, flagged in decisions.md). True max grows from vanilla's 20 points (10 icons) up to 60 (30 icons) as Survivalist levels. `HungerOverlay` replaces vanilla's bar entirely via `RegisterGuiLayersEvent#replaceLayer(VanillaGuiLayers.FOOD_LEVEL, ...)`, reusing vanilla's own icon sprites — no mixin needed anywhere, for either the mechanic or the display. Cook (renamed from the old "Chef" placeholder) boosts cooked-food restoration, XP'd on eating a cooked item specifically (a filled-in assumption — "XP from cooking" was considered and rejected over multiplayer furnace-ownership ambiguity). 6 new unit tests for `PlayerHunger`'s pure clamping logic; the tick/eating mechanism itself isn't unit-testable (needs a live `ServerPlayer`). Boot-smoke-tested clean via `runServer`/`runClient`; **in-game behavior (eating, regen, starvation, sprint-lock, overlay look) not yet confirmed**. This work also inserted a new Section 10 into design-document.md and renumbered everything after it (old 10→11 through 15→16) — see decisions.md for the full mapping before trusting an old cross-reference's section number.

**Second round of Survivalist/Cook playtest fixes, 2026-09-24** — see [context/decisions.md](context/decisions.md). Real in-game testing surfaced four issues, three fixed:
- **Attachment sync bug (real, affected every skill)**: mutating an object returned by `getData()` does not trigger a client resync in NeoForge — only `setData`/`removeData` do. This silently broke the hunger overlay and likely Lumberjack/Miner's `SpeedMultiplier` too, undetected until now. Fixed by adding explicit `player.syncData(...)` calls after every in-place mutation of `PLAYER_HUNGER` (`HungerListener`, `DebugCommands`) and `PLAYER_SKILLS` (centrally in `api.Lyfe#addXp`, covering all skills at once).
- **Full-eating not blocked**: decoupling hunger broke vanilla's own "can't eat when full" check, since it only ever sees the pinned real food level. Fixed with a new `HungerListener#onUseItemStart` that cancels `LivingEntityUseItemEvent.Start` for non-`canAlwaysEat()` food at true-max.
- **Burn-kill Cook XP attribution**: originally checked the killing blow's damage-source entity, which misses "ignited with Fire Aspect, then died later purely from burning" (no entity on that final source). Fixed to use `LivingEntity#getLastHurtByPlayer()` — vanilla's own general kill-credit tracking (100-tick memory), which covers this case correctly.
- **Not fixed, documented as a known limitation**: the hunger overlay's icons overlap the oxygen bubble HUD while swimming. Vanilla positions air bubbles via a private, stateful field (`Gui#rightHeight`) that only vanilla's own HUD layers coordinate through — a custom `GuiLayer` can't participate without also replacing air-bubble rendering. Deferred, tied to a future **Swimmer** skill (more bubbles past vanilla's cap, swim speed) that would need the same custom-overlay treatment `HungerOverlay` uses.
- Debug commands (`/lyfe xp`, `/lyfe hunger`) also stopped working mid-testing; root cause pragmatically resolved by lowering `DebugCommands`' permission from gamemaster to `LEVEL_ALL` rather than continuing to chase why `ops.json` didn't take effect as expected — see decisions.md for the full debugging trail.

**Confirmed live, 2026-09-24**: `/lyfe` commands work and the burn-then-later-death Cook XP trigger fires correctly. Survivalist & Cook (Phase 2.5) considered done for now; the oxygen-bubble overlap remains an open, documented limitation deferred to a future Swimmer skill.

**`.location` overlay now renders one line per Cartographyr Layer, 2026-09-24** (see [context/decisions.md](context/decisions.md)) — Cartographyr gained an open, trust-based `Layer` registry (id + label + placement); Cartographyr owns only the registry as data, Lyfe owns all rendering. `LocationTracker` now groups detected entities by `layerId` instead of picking one arbitrary entity, preferring `CONSTRUCTED` over `NATURAL` within the shared built-in `Location` layer (a settlement inside its own surrounding natural region). `LocationPayload`/`ClientLocationState`/`LocationOverlay` all reshaped from a single string to a placement-sorted `List<LocationLine>`, rendered as a stacked block (highest placement on top, `Location` at placement 0 on the bottom, per the user's spec). Boot-smoke-tested clean with both mods loaded; **real in-game confirmation of actual multi-line stacking is still pending** — no second layer (e.g. a Territory mod) exists yet to exercise it, only the single `Location` line has been exercised so far.

**Persisted player knowledge, Cartographyr/Historian skills, sign/map mechanic implemented 2026-09-24** (design doc Section 9, Phase 4/5) — see [context/decisions.md](context/decisions.md). New `.knowledge` package: `PlayerKnowledge` (the real thing `.location` was a stand-in for — `LocationPrecision`/`KnowledgeEntry` model Section 9.3's Unknown/Relative/Approximate/Exact/Named/Visited/Historically-Known table exactly), `KnowledgeReference` (embedded sign/map data), `SignListener` (placement/reading), `WritingScreen`/`OpenWritingScreenPayload`/`SubmitWritingPayload`/`ClientWritingRequest`/`WritingTarget` (the authoring dialog and its networking). `location.LocationTracker` now calls `PlayerKnowledge#markVisited` for everything it detects before displaying it — physical presence auto-grants exact knowledge, so the overlay is knowledge-gated by construction, resolving the "honest simplification" flagged in the two previous rounds. `Skills.java` gained `CARTOGRAPHYR_ID`/`HISTORIAN_ID` (Knowledge category, gated on Cartographyr, a new slower `slowCurve()`) — Historian has no XP mechanic yet at all, deferred until books/NPC dialogue exist (confirmed with the user).
- **Real fidelity simplification, confirmed with the user before building**: signs are real vanilla `Blocks.OAK_SIGN` blocks (not a new custom block/model), placed on the clicked fence post with a `KnowledgeReference` attached to the `SignBlockEntity` via a new NeoForge attachment; maps are a plain item with a display name, not a rendered minimap texture. Both fully functional, just not visually bespoke.
- **A real soft-dependency bug found and fixed during implementation**: `PlayerKnowledge`/`KnowledgeReference` originally used Cartographyr's `EntityId` type directly, but both back attachments/items registered **unconditionally** — their static `CODEC` initializers would have force-loaded Cartographyr classes on a Cartographyr-less server, a failure mode the established "only construct the consumer class conditionally" pattern doesn't protect against. Fixed by keying everything on a raw `long` instead, with conversion only at the two Cartographyr-gated consumer classes. **Verified empirically**: `runServer` booted clean both with Cartographyr's jar present and with it physically removed from `run/mods/`.
- 10 new unit tests (`PlayerKnowledgeTest`, `SignListenerTest`'s `levelCap`) — the rest of the mechanic (right-click events, real block/entity placement) isn't unit-testable, same limitation as `natural.NaturalRegionDiscovery` in Cartographyr. Boot-smoke-tested clean; **real in-game confirmation of the write/read/XP loop is still pending**.

**Directional signposts, free text removed, dialog layout fixed — 2026-09-24 (same day, second round of feedback)** — see [context/decisions.md](context/decisions.md). Signs now auto-rotate on placement so a bottom-line text arrow (`--->`/`<---`) points at the referenced place. Distance shows on the line above the arrow once `embeddedPrecision == EXACT`. Free text mode is gone entirely — `KnowledgeReference`/`SubmitWritingPayload` dropped their `Optional` wrapping, `WritingScreen` lost its mode toggle/`EditBox`. Confirm/Cancel now anchor to the bottom of the screen instead of a fixed offset that was frequently off-screen.

**Sign rotation bug found via playtest and fixed, same day (third round)** — the first version pointed the arrow backwards and put the text on the opposite side from the placer. Root cause: `RotationSegment`'s `ROTATION` value is offset 180° from the sign's actual front-facing direction. Fixed and re-anchored to a concrete, independently-verifiable vanilla fact (not just internal self-consistency, which is what the first attempt relied on and which turned out to be insufficient) — see decisions.md for the full worked example.

**Arrow-glyph "fix" tried and retracted the same day (fourth then fifth round)** — a playtest report claimed the arrow was backwards after the rotation fix, prompting a mirrored `arrowFor` mapping; immediately retested and the report turned out to be a false alarm (the tester had gotten turned around in-game at night). Reverted `arrowFor` to its original, direct mapping — the rotation-offset fix (third round, above) is unaffected and still believed correct. `arrowFor(boolean targetIsRight)` stays extracted as its own testable helper (was an inline ternary before). 9 total unit tests across the rotation/arrow math (`isRightOf`, `bearingDegrees`, `frontFacingBearingDegrees`, `arrowFor`). **Still not re-confirmed in-game as of this entry.**

**Maps now auto-render as real vanilla filled maps, 2026-09-24** (see [context/decisions.md](context/decisions.md), [context/classes/TerrainMapRenderer.md](context/classes/TerrainMapRenderer.md)) — the map branch of `SignListener.handleSubmit` no longer inserts a plain placeholder item; it resolves the target's real dimension, builds a genuine `Items.FILLED_MAP` via `MapItem.create`, and fills its full 128x128 grid in one synchronous pass using a new `TerrainMapRenderer`, a port of vanilla's own `MapItem#update` per-cell sampling/coloring logic (dominant `MapColor` via a Guava `Multiset`, water-depth/height-diff `Brightness`) with the player-relative/incremental-only parts (radius, per-tick throttling, dithering, ceiling-dimension case) dropped in favor of a one-shot full-grid fill. Confirmed via decompiled-source research that `MapItem.getSavedData` requires the item to actually be `Items.FILLED_MAP` for the texture to render at all, regardless of attached components. New `mapScaleFor`/`geometryCenter` helpers in `SignListener` (the latter shared with sign placement). No chunk-loading step needed — `Level#getChunk` loads-or-generates on demand; a far-away/never-visited target may cause a brief one-time chunk-generation hitch, an accepted cost not addressed in this pass. 3 new unit tests for `mapScaleFor`. **Confirmed live 2026-09-24/25**: a far-away target took ~4 seconds to render with no perceptible server lag — the accepted-cost tradeoff holds up in practice.

**Signs/maps rebuilt on genuinely vanilla items, 2026-09-25** (see [context/decisions.md](context/decisions.md)) — after live playtesting the special-trigger-item design above, the user asked for it to ride on real vanilla items/interactions instead, and it was rebuilt the same day. `ModItems.CARTOGRAPHYR_SIGN`/`CARTOGRAPHYR_MAP` are gone entirely. Signs now place through vanilla's own `Items.OAK_SIGN` pipeline; `LyfeModClient` injects a "Cartographyr" button into vanilla's own `SignEditScreen` (via NeoForge's `ScreenEvent.Init.Post`) when a freshly-placed sign sits on a fence post, routing through a new `RequestWritingScreenPayload` since a GUI button click has no server-side interaction event to hang off of otherwise. Maps are now triggered by right-clicking any plain vanilla `Items.MAP`/`Items.FILLED_MAP` directly in hand (`SignListener#onRightClickItem`) — the rendered result stays a completely ordinary `Items.FILLED_MAP`, no item frame required. Two anti-exploit answers came from the user before building: a Cartographyr sign can't be re-edited and a Cartographyr map can't be re-targeted, so a single physical item can't be reused to harvest unlimited knowledge; the Cartographyr sign button only ever appears on a sign's first edit, on a fence post. One real access hurdle (`AbstractSignEditScreen#sign` is `protected`, no public getter) was resolved with a cached reflective field read rather than an access transformer, to avoid guessing at this NeoForge version's AT syntax for a one-off read. `./gradlew build`/`test` green (all 13 tests unaffected), boot-smoke-tested clean via `runServer` with both mods loaded.

**Playtested same day**: sign button/binding confirmed working, **sign rotation math confirmed correct live for the first time ever** (unchanged since it was written, just never empirically verified until now). One apparent bug turned out not to be one, and a real bug was found and fixed: `onRightClickItem` was unconditionally cancelling every map right-click, silently breaking vanilla's own `EmptyMapItem#use` (blank map -> a real map of the player's surroundings) — decompiled-source research confirmed that's the actual class backing `Items.MAP`, and `MapItem` itself has no general `use()` override. Fixed by gating the picker-opening branch behind sneak (`player.isShiftKeyDown()`); a plain right-click on an unbound map is now left alone, reading a bound map is unaffected (ungated, since it never conflicted with vanilla behavior).

**Follow-up playtest confirms the fix, plus the last untested piece finally exercised** (see [context/decisions.md](context/decisions.md)) — a report that plain right-click still instantly filled a whole vanilla map turned out to be genuine, unmodified vanilla behavior (the map showed the player's own position marker, which this mod's maps never include, proving it was really vanilla's; the dev world's 16-chunk view distance already covers a scale-0 map's full footprint, so there was nothing left to reveal gradually) — no further fix needed. Separately, a new debug command, **`/lyfe knowledge reset [target]`** (`DebugCommands`), was added specifically to finally test genuine Cartographyr XP-on-read — every prior playtest round had the tester already knowing the test locations. With it: **confirmed working**, two genuine reads granted XP correctly and a re-read of the same place correctly declined. This closes out the last open item from this entire mechanic, going all the way back to when it was first built 2026-09-24.

**Composing Cartographyr's new Designation/ruin data into display text, 2026-09-25** (see [context/decisions.md](context/decisions.md)) — Cartographyr gained an open `designation` field on `GeographicEntity` (a settlement's tier, e.g. "Village"/"City," stripped out of `name`) plus a compositional word-pool naming rewrite (see that mod's own decisions.md), both from the user describing how they originally hand-rolled settlement/region names with combinable word lists and wanting Designation split out so an external town-management mod could own/upgrade it. First built as Lyfe's own `geo.DisplayText#forEntity` — turning `name`+`designation`+`lifecycleState` into the text a player actually reads (`"Lost Village of Stonecrest"`-shaped, ruin prefix seeded off the entity's own id so it doesn't flicker between prefixes across repeated calls) — then **moved into Cartographyr the same day** after the user pointed out that leaving composition to each consumer risked two mods disagreeing about the same place's display text; Lyfe's copy was deleted and `SignListener#openWritingScreen`/`handleSubmit`/`LocationTracker#sendLocation` repointed to Cartographyr's canonical `geo.DisplayText`/`Cartography.getDisplayText`, replacing every direct `geo.name()`/`entity.name()` read. `./gradlew build`/`test` green against Cartographyr's updated (non-breaking) API, boot-smoke-tested clean. **Confirmed live the same day** via a ~4-hour `runClient` session, no crashes: the overlay correctly showed composed text for real settlement discoveries ("Village of Bramton," "City of Corwic," "Settlement of Bramley," "Village of Dernot") and real natural-region names ("The Ancient Woods," "The Boundless Flat," etc.), exactly as designed.

**Whole-tree-clear branch bug fixed, per-skill whole-structure-chance caps, 2026-09-25** (see [context/decisions.md](context/decisions.md)) — playtest report: chopping a whole tree left branch logs behind. Root cause (found via a read-only Explore subagent investigation): `WholeStructureClear`'s flood-fill only checked the 6 face-adjacent neighbors, but vanilla branch logs sit diagonally offset from the trunk, so they were simply unreachable — fixed by widening to all 26 neighbors in the surrounding 3x3x3 cube. Miner shares this exact algorithm and had the identical latent limitation, just rarely noticeable since ore veins tend to be compact/face-connected already — fixed for both at once. Separately, `GatheringListener`'s whole-structure-chance curve (previously one shared 10%-at-level-50 curve for both skills) split into two: Lumberjack caps at 20% at level 50, Miner at 30%, per the user's request. `./gradlew build`/`test` green, boot-smoke-tested clean. **Live in-game confirmation (chop a branchy tree, check the new chance caps feel right) is still pending.**

**Cartographyr skill fleshed out: distance, writer XP/attribution, 10-level curve, rotation slop, 2026-09-25** (see [context/decisions.md](context/decisions.md)) — the user's own playtesting flagged that signs only ever showed distance for `EXACT` knowledge, even though most real knowledge is less precise. Built out in one pass: `KnowledgeReference` gained a `writerId`, so `handleRead` can now credit Cartographyr XP back to whoever wrote a sign/map when someone else learns from it — **including if the writer is offline**, via a new `api.Lyfe#addXp(MinecraftServer, UUID, SkillId, long)` that loads/saves an offline player's attachment data directly via `PlayerDataStorage` + a scratch `FakePlayer` (researched against the decompiled source first, confirmed this uses the exact same attachment-persistence codec path as the online case, not a shortcut). New `DistanceText` shows a sign's distance in feet/miles (1 block = 1 meter), fuzzed by knowledge completeness, gated to writer level 2+; sign rotation gets a matching random slop for imprecise knowledge, both rolled once at write time. Cartographyr also got its own dedicated 10-level curve (previously shared a 1-50 curve with Historian).

**Location knowledge reworked into a real KnowledgeFactor set; creation XP restricted to maps, same day** (see [context/decisions.md](context/decisions.md)) — two corrections from the user before testing the above: (1) the old single-tier `LocationPrecision` (RELATIVE/APPROXIMATE/EXACT) wasn't meant to stay as an "interim mapping" for distance variance — knowledge is now really tracked as a `Set<KnowledgeFactor>` (`DIRECTION`/`DISTANCE`/`POSITION`), each independently worth 10% accuracy, purely additive (`PlayerKnowledge#learnLocationFactors`), reaching exact (0% variance) once all three are known; `LocationPrecision` was deleted entirely. (2) Creation XP was meant for **maps only** — a bound sign, once broken, drops back to a completely ordinary reusable vanilla sign item, so granting XP there would allow infinite free farming by breaking/rebinding the same sign; a map consumes a real, non-recoverable item and can't be re-targeted once bound. Material cost factoring into XP balance is now a standing design principle, not just this one fix. `./gradlew build`/`test` green (tests rewritten for the new model), boot-smoke-tested clean.

**First live playtest round: eight fixes, 2026-09-25** (see [context/decisions.md](context/decisions.md)) — the KnowledgeFactor mechanic finally got a real `runClient` playtest, unblocked by two new debug commands (`/lyfe knowledge learn <x> <z> <count>`, then `/lyfe knowledge learnrandom <count>` — needed because there was previously no way to reach a genuinely *partial* knowledge state solo). Findings and fixes: (1) the debug grant's reported knowledge count and what a sign/map can actually embed can legitimately differ (writer-quality cap, not a bug) — `SignListener#levelCap` widened to `public` so the debug commands can report both numbers; (2) signs now show the bare name only (new `DisplayText.shortForEntity` in Cartographyr), not the full designation-prefixed form, which ran off a sign's ~15-char line — maps keep the full form; (3) `mapScaleFor`'s margin dropped 3x → 1.5x footprint width so small villages aren't zoomed out past legibility; (4) `learnrandom` no longer auto-resets, so repeated calls accumulate instead of wiping; (5) Miner's whole-vein-clear cap raised 30% → 40%; (6) Lumberjack's whole-tree branch fix **confirmed live**, diagonal branches caught correctly now; (7) XP-gain chat messages now suppressed once a skill hits max level (new `api.Lyfe#isMaxLevel`, checked at every message site); (8) bonus-yield chance doubled (0.5%/level → 1%/level, cap 25% → 50%). `./gradlew build`/`test` green in both repos, boot-smoke-tested. **Live re-confirmation of all eight is still pending — this entry captures the fixes, not a second playtest round's results.**

**Location overlay staleness bug fixed, same day** (see [context/decisions.md](context/decisions.md)) — playtest report: entering a cherry blossom biome, the overlay's location never updated, and stayed wrong through death/respawn and even a full relog. Two bugs: (1) cherry groves had no biome profile in Cartographyr at all (fixed there, see that repo's decisions.md); (2) the real bug — `LocationTracker#onPlayerTick`/`onPlayerLoggedIn` both silently skipped sending any update whenever nothing was detected, instead of letting the overlay correctly clear. That's also why relogging didn't help: the client's overlay state isn't reset by reconnecting, and the server-side bug meant it never got told to clear either. Fixed by removing both early returns — an empty detection result now always flows through and correctly blanks the overlay once confirmed (existing debounce logic handles it with no special-casing). `./gradlew build`/`test` green.

**Merchant skill built: 1:1 NPC-trade XP, up-to-20% price bonus, Coin Purse tier integration, 2026-09-26** (see [context/decisions.md](context/decisions.md)) — new `.merchant` package (`MerchantListener`, `CoinPurseTierUnlocks`), a real `compileOnly` dependency on Yconomics (mirroring the Cartographyr pattern exactly, including a matching optional soft dependency in `neoforge.mods.toml`), registered only when Yconomics is loaded since the whole skill is about Coin Purse integration. `TradeWithVillagerEvent` (researched against the decompiled source; fires post-completion, covers both `Villager` and `WanderingTrader`) grants XP 1:1 off each trade's raw, undiscounted `ItemCost` count, auto-raises Coin Purse tier every 2 levels up to T5/level 10 (unchanged from the original 7-point spec), and pays a level-scaled price bonus both ways — a real buy-side discount via vanilla's own `specialPriceDiff` mechanism (reset on container close, since that field lives on the shared villager entity, not per-player), and a sell-side bonus paid as bonus nuggets directly into the inventory (no offer field exists to boost a trade's result). T6-T8 are purchase-only at levels 25/35/45, gated by a new reusable `yconomics.shop.PurchaseLock` concept (see that repo's decisions.md) rather than auto-granted — but the actual vendor selling those tiers is an explicit stub, seller/price undecided. `./gradlew build`/`test` green in both repos; **live confirmation is still pending.**

**`LocationTracker` updated for Cartographyr's Region/Settlement layer split, 2026-09-26** (see [context/decisions.md](context/decisions.md)) — Cartographyr replaced its former shared `Location` layer with separate `Layer.REGION_ID`/`Layer.SETTLEMENT_ID` layers, so destroying a settlement no longer requires touching the natural region underneath it. New `mergeRegionIntoSettlement` step in `detectCandidates` drops the Region entry whenever a Settlement entity is also present at the same point, so the two layers still render as one HUD row (not two) the way the old shared-layer collision used to guarantee automatically. `./gradlew build`/`test` green, whole-suite `sync-mods.sh` rebuild green, `runServer` boot-smoke-tested clean; not unit-tested (same live-`ServerLevel`/`ServerPlayer` limitation as the rest of this class).

**Zone/Plot HUD reworked to a fixed two-line format, 2026-09-27** (see [context/decisions.md](context/decisions.md)) — replaced the earlier "one line per Cartographyr Layer" model entirely, per explicit user request after Settlemynts' plot subdivision Milestone 1 shipped without this side ever actually being wired up. Line 1 is the settlement/region's display name; line 2 is "Town Proper"/"No Man's Land"/"Outskirts"/a plot's own name (or "Residence"). `LocationTracker`/`LocationPayload`/`ClientLocationState`/`LocationOverlay` all rewritten to match; also now correctly filters to `LifecycleState.REALIZED` entities, closing a real gap flagged (but not enforced anywhere) since 2026-09-26. **The exact priority order is a judgment call on ambiguous wording** — see `context/classes/LocationTracker.md`'s own flag for correction once actually seen in-game. `./gradlew build`/`test` green, whole-suite rebuild + boot-smoke-test clean.

**Label mapping corrected, same day** (see [context/decisions.md](context/decisions.md)) — the first version had "Town Proper"/"Outskirts" swapped. Corrected: a plot's own buffer → "Town Proper"; the settlement's real built area with no plot/plot-buffer → "Outskirts"; the settlement's outer padded buffer only → "No Man's Land" (unchanged). `./gradlew build`/`test` green.

Next: **live confirmation of the corrected 2-line HUD** — walk between a settlement's outer buffer ("No Man's Land"), its real interior with no plot ("Outskirts"), a plot's own buffer ("Town Proper"), and a finalized plot (its name) to confirm the resolution now reads correctly. Also still pending: **live re-confirmation of the overlay-staleness fix** — walk into a still-unmapped spot (deep ocean, a cave) and confirm the overlay correctly goes blank instead of freezing. (The cherry-grove fix is considered settled -- not worth a dedicated re-test, since finding one on demand isn't practical.) Also still pending: the **second playtest round** for the eight fixes from the entry above, especially the writer-cap-clarifying debug message and the tighter map zoom, plus a dedicated confirmation pass for distance/rotation-slop and offline-writer XP-crediting. Separately: confirm the overlay's visited-gating doesn't regress the single-`Location`-line case — still not done, the one remaining loose end from the Layer-registry work. The player-founded-settlement half of Phase 3.5 belongs to the future **Settlemynts** mod now (not Cartographyr, not Lyfe — see Cartographyr's decisions.md, 2026-09-24) — that future mod is also the natural first real consumer of Cartographyr's new `setDesignation`/`setSpecialStatus` API, upgrading a settlement's tier over time rather than leaving it at Cartographyr's one-time size-based starting guess. A noted-for-later idea worth remembering: an "Explorer" skill (name TBD — may overlap with Expeditionist or the Cartographyr skill, not resolved) gaining XP per new world-knowledge entry, eventually evolving `.location` into a real minimap — see decisions.md. Also worth eventually revisiting: every remaining placeholder magnitude (XP/speed/Cook-bonus/writer-quality-level-thresholds) is still an untuned guess, flagged as such in code. Design doc Section 9.1 still describes the old special-trigger-item sign/map flow and needs an update pass to match the 2026-09-25 vanilla-item rewrite.

**Real-terrain minimap added, 2026-09-29** (see [context/decisions.md](context/decisions.md), [context/classes/Minimap.md](context/classes/Minimap.md)) — the "eventually evolving `.location` into a real minimap" idea noted below, now built: a persistent top-right `GuiLayer` (new `.minimap` package) showing real terrain, rendered entirely **client-side and asynchronously** (the user's own suggestion) by porting `knowledge.TerrainMapRenderer`'s exact sampling technique onto the client's own already-loaded `ClientLevel` — zero server compute or network traffic for terrain. `location.LocationOverlay` now anchors directly beneath it. Zoom scales with the player's Cartographyr skill level plus a player-steppable zoom (new `]`/`[` keybinds); nearby Settlemynts plot/settlement outlines come from a small new server-side tracker (no new Cartographyr API needed — reuses the existing whole-dimension `findEntities` scan, filtered to a bounding box in Lyfe itself). Fixed (north-up) orientation only this pass — Auto-Rotate and a future full-size "M" map screen are both explicitly deferred, not built. `./gradlew build`/`test` green, whole-suite rebuild green.

**Two real bugs found and fixed the same day, then confirmed live** (see decisions.md) — outlines could draw outside the minimap's own box (fixed with `enableScissor`/`disableScissor`), and not-yet-finalized Settlemynts stakes were invisible entirely (Cartographyr only ever knows about a plot/settlement once it's finalized) — fixed with a new client-side-only `ClientGhostMarkerOutlines`, reading Settlemynts' own ghost stake entities directly by a hardcoded `Identifier` (no compile dependency), drawn as unconnected dots. **Confirmed live, 2026-09-29**: "The mini-map is good enough for now i think."

**Minimap default switched to Auto-Rotate, 2026-09-30** (see [context/decisions.md](context/decisions.md)) — Auto-Rotate itself was already fully built/wired-up 2026-09-29 for a one-off live test, but that request was never a standing "make this the default" instruction, so it stayed off afterward (a real doc gap -- no decisions.md entry ever recorded that 2026-09-29 change at all, caught only when the user asked "Didn't I ask you to change the mini-map default to auto-rotate?" and this file had no record of it). `ClientMinimapState.autoRotate` now defaults `true`. `./gradlew build` green. **Confirmed live, 2026-09-30** — "all 3 look good."

**Multi-mod dev testing**: `C:\Users\benja\MinecraftMods\sync-mods.sh` (outside both repos, not committed to either) builds every mod in the suite and cross-copies jars into each other's `run/mods/`, so any one project's `runClient`/`runServer` loads the whole suite together. Re-run it after code changes in either mod before a combined playtest.

**Reincarnation skill built, 2026-10-01** (see [context/decisions.md](context/decisions.md), [context/classes/Reincarnation.md](context/classes/Reincarnation.md), design-document.md Section 17) — new skill, fully specified by the user up front: XP on every death; each level protects one more specific inventory/equipment slot from the normal death-drop, in a fixed order (Hotbar 1/Chest/Hotbar 2/Legs/Hotbar 3/Helmet/Hotbar 4/Boots/Offhand/rest of hotbar). New `reincarnation` package (`ProtectedSlot`/`ReincarnationSlots`/`ItemClassification`/`ReincarnationListener`) — this mod's first use of `LivingDeathEvent`/`PlayerEvent.Clone` anywhere. Protected hotbar/offhand slots are type-filtered to weapon/tool/torch/food only (armor slots never are); `GameRules.KEEP_INVENTORY` being on skips slot-clearing entirely but still grants XP. Follows the established "every skill hand-builds its own listener" precedent — no generic `SkillEffect` engine used. 7 new unit tests, `./gradlew build`/`test` green, whole-suite rebuild green. **Confirmed live, 2026-10-02** — death correctly grants Reincarnation XP. Slot-protection itself (the right slot surviving at each level, the `keepInventory` interaction) hasn't been specifically exercised yet.

**Transient XP bar HUD built, replacing every chat-style XP announcement, 2026-10-02** (see [context/decisions.md](context/decisions.md), [context/classes/XpBar.md](context/classes/XpBar.md), design-document.md Section 12) — explicit user QoL request. New `xpbar` package: a bar per skill fills to the new level then fades after 3 seconds (the user's own spec); simultaneous gains in different skills get independent bars, stacked above the hotbar (positioning/ordering left to this pass's own judgment). Centralized in `api.Lyfe#addXp` itself (not per-skill-listener) so every current and future skill gets a bar for free — confirmed for Merchant, which never had a chat message at all. Removed every real "+N XP (Level M)" chat announcement across Lumberjack/Miner, Survivalist/Cook, Cartographyr, and Reincarnation (two adjacent zero-XP informational messages were deliberately kept, since no XP was granted for a bar to show). 5 new unit tests, `./gradlew build`/`test` green, whole-suite rebuild green. **Confirmed live, 2026-10-02** — "Xp bars look great."

**Swimmer skill built, 2026-10-02** (see [context/decisions.md](context/decisions.md),
[context/classes/Swimmer.md](context/classes/Swimmer.md), design-document.md Section 18) — the
mechanic recorded 2026-09-26 but deferred, built this session. New `.swim` package, same
decoupled-true-value shape as `.hunger`: XP is banked (not granted) per bubble of air lost while
submerged, paid out only as those bubbles actually refill while breathing; drowning damage wipes
whatever's left of the bank instead of paying it out. Custom `SwimmerOverlay` replaces vanilla's
10-bubble air bar with one that grows to 30 as Swimmer levels, same shape as `HungerOverlay`'s own
30-icon cap. Two live-playtest corrections landed the same day: the XP rate (was 1/tick, reached max
level in ~5 minutes — now a flat 2 XP per whole bubble lost) and payout timing (was one lump the
instant breathing resumed — now incremental, one bubble's worth as each bubble actually finishes
refilling, so an interrupted dive can't grant XP for air that never really recovered). 9 new unit
tests, `./gradlew build`/`test` green, whole-suite rebuild green. **Confirmed live, 2026-10-02** —
"both look good"; passive-effect values by level reviewed and confirmed acceptable, including a
known integer-division "dead zone" in the recovery-rate formula (no bonus below level 13, flagged
not fixed).

**Crafting overhaul Slice 1 built, 2026-10-02** (see [context/decisions.md](context/decisions.md),
[context/classes/CraftingOverhaul.md](context/classes/CraftingOverhaul.md), design-document.md
Section 19) — Researcher and Crafter skills, server-scoped randomly-generated recipes for
Sword/Pickaxe/Axe/Shovel/Hoe across Stone→Netherite, and the Quality system. A mid-design pivot
during planning dropped the originally-assumed 2D shaped-recipe idea entirely: recipes are an
unordered ingredient+quantity list, crafted through Lyfe's own new `CraftingStructureMenu` rather
than vanilla's `RecipeManager`/crafting grid — this sidesteps a real technical dead end found during
research (vanilla's own recipe matching has no player reference at all, so per-player "do they know
this recipe" gating would otherwise need a mixin, which this project has none of anywhere). Vanilla's
real Stone/Iron/Gold/Diamond/Netherite tool recipes are removed via `ModifyRecipeJsonsEvent` (the
only real removal mechanism, confirmed against the decompiled source) so players can't bypass the
new system at a plain crafting table. New Research Bench structure (learn a recipe by destroying/
damaging an item there) and four new tiered crafting-structure blocks (Crafting Mat/Tinker Bench/
Crafting Table/Engineer's Bench) — Lyfe's first custom Blocks/BlockEntities/Menus ever, templated off
sibling mods' existing patterns (Settlemynts' Guardhouse, Blueprynts' Construction Box). 4 new unit
tests, `./gradlew build`/`test` green, whole-suite rebuild green. **Not yet live-tested.** Armor, the
Cook rework, cooking structures, and Settlemynts auto-crafting are explicit follow-up slices.

**Crafting overhaul Slice 1 confirmed live, 2026-10-02** (see
[context/decisions.md](context/decisions.md)'s long run of same-day entries,
[context/classes/CraftingOverhaul.md](context/classes/CraftingOverhaul.md)) — after the initial build
(Researcher/Crafter skills, server-scoped random recipes, the research gate, Quality), a full round of
live playtesting surfaced and fixed a real string of bugs in one session: a Gold-tier naming bug that
silently broke that whole tier end-to-end (vanilla's real item id is `golden_sword`, not `gold_sword`
— the material's own name vs. the tool/weapon adjective), a malformed shapeless-recipe JSON for the
new Tier 1 Crafting Station, a client/server tier-mismatch crash in the crafting-structure menu, then
a full UI redesign (ingredient-grid → recipe-list-with-cost-panel, per explicit user request after
comparing against vanilla's own creative-inventory item browser) that itself went through a
translucent-background bleed-through bug, missing item icons, overlapping buttons, an invisible-text
bug (custom colors missing their alpha channel), a request to restyle to vanilla's classic beveled
chrome instead of a flat dark theme, and finally a couple of alignment/spacing fixes on both the
Crafting Structure and Research Bench screens. **User confirmation on the final round: "Ok that looks
good."** `./gradlew build`/`test` green throughout, whole-suite rebuild green. Armor, the Cook rework,
cooking structures, and Settlemynts auto-crafting remain explicit follow-up slices, not built.

**Skills screen built, 2026-10-02 (design doc Section 13)** — the Advancements-tab idea resolved
into a fully custom "Skills" screen (keybind **K**), explicitly *not* reusing vanilla's Advancement
screen at all, per the user's own explicit choice when offered the alternatives. Scrollable list of
every available skill: icon, what grants its XP, a one-line summary, current level, and live
benefit lines showing real current values (never formulas) — every formula stays exactly where it
always lived (`GatheringListener`, `HungerListener`, `SwimmerListener`, `SignListener`,
`MerchantListener`, `ReincarnationSlots`, `ResearcherConstants`, `CrafterConstants`); the only new
code is `skill.SkillCopy` (icon/copy data), `skill.SkillBenefits` (a thin dispatcher), and
`skill.client.SkillsScreen` itself. Several real bugs found and fixed across live-test rounds: text
not wrapping, rows overlapping (a row-height formula that forgot to count the icon/name header),
and a genuine accuracy bug in Merchant's Coin Purse tier display (was recomputing from the Merchant
level formula instead of reading the player's real Yconomics tier, which only advances on an actual
completed trade) — plus a round of wording/content fixes (seconds instead of ticks for Swimmer,
clearer Cartographyr accuracy labels, Reincarnation showing only unlocked slots + next, Crafter's
"Unlocked Item Tier" label, Merchant's icon). **User confirmation: "this looks good."**
`./gradlew build`/`test` green throughout, whole-suite rebuild green.

**Dev environment gotcha (found 2026-09-24, see decisions.md)**: `/lyfe` debug commands require gamemaster permission, which the dev test user ("Dev") only has if `run/ops.json` actually lists them (level 4) — it's `[]` by default and stays that way silently, since nothing else in the normal dev loop needs op. If a `/lyfe` command ever appears to "not exist" despite compiling and boot-testing clean, check `ops.json` before suspecting the code — this exact thing happened and wasted real debugging time on `/lyfe hunger` before the actual cause (an empty `ops.json`, not a registration bug) was found. `run/` is gitignored, so this fix doesn't persist across a fresh checkout or `./gradlew clean`; Dev's UUID is `380df991-f603-344c-a090-369bad2a924a` (from `run/usercache.json`) if it needs re-adding.

**Debug item grant removed; crafting-overhaul items contributed to Kyt's "Dev" Kyt, 2026-10-02**
(see [context/decisions.md](context/decisions.md)) — `LyfeMod#onPlayerLoggedIn` (the old
unconditional-on-login debug item grant) is gone entirely; those items are now only available via
Kyt's mod-managed "Dev" Kyt (`/kyt getDev`, see Kyt's own CLAUDE.md for the full cross-mod design).
Lyfe gained a new optional `compileOnly` dependency on Kyt purely to contribute its own 5 custom
crafting-overhaul items into that Kyt. `./gradlew build`/`test` green, whole-suite rebuild green.
**Confirmed live, 2026-10-02** — "all looked good enough to move on for now."

**Plot/plot-buffer knowledge stopped at the source; sign/map picker restricted to real settlements, 2026-10-02** (see [context/decisions.md](context/decisions.md)) — the user discovered that simply walking through a Settlemynts settlement's plots was writing a `PlayerKnowledge` entry per plot (via `location.LocationTracker#resolve`'s unconditional `markVisited`), which could clutter the Cartographyr-skill sign/map known-places picker (capped at 8 entries) enough to push the actually-wanted settlement off the list. After discussing whether individual-plot knowledge has any real future use, the user concluded no — a future "label a specific shop/plot" feature should read Cartographyr's authoritative data directly (Mayor/Town-Planner signage tooling), not a player's personal discovery log. Fixed in two places: `LocationTracker#resolve` no longer calls `markVisited` for Settlemynts plot/plot-buffer entities (still resolved locally for the HUD's own "Residence"/"Town Proper" text, which never reads `PlayerKnowledge`); `knowledge.SignListener#openWritingScreen`'s known-places filter narrowed from "any `Classification.CONSTRUCTED` entity" to "on `Layer.SETTLEMENT_ID` and `EntityType.SETTLEMENT` specifically" (defense-in-depth against already-saved plot/settlement-core knowledge). Cartographyr also gained a layer-indexed `findEntities` overload as part of the same cleanup (see its own CLAUDE.md), used by Settlemynts' settlement-distance check. `./gradlew build`/`test` green in Lyfe, Cartographyr, and Settlemynts; whole-suite rebuild green. **Confirmed live, 2026-10-02** — "all 4 look good," via a `runClient` session founding a settlement, staking/finalizing a plot, and walking through every zone state with no regressions.

**Unbreakable Equipment built and confirmed live, 2026-10-06/07** (see [context/decisions.md](context/decisions.md), [context/classes/UnbreakableEquipment.md](context/classes/UnbreakableEquipment.md)) — user request: tools and armor never actually break; at the point vanilla would destroy an item it goes inert instead (no block-breaking/combat damage for a tool at 0 durability, 0 armor/toughness/knockback-resistance for armor, but the item always stays in inventory/equipped). New `durability` package: `durability.mixin.ItemStackUnbreakableMixin` (Lyfe's first-ever Mixin, clamping `ItemStack#applyDamage` at `maxDamage - 1` so `isBroken()` never becomes true — the single choke point every vanilla break path funnels through, confirmed against the decompiled source with no event-based alternative existing), `UnbreakableToolListener` (zeroes mining speed/melee damage at zero), `UnbreakableArmorListener` (a per-tick counter-modifier, needed specifically because the mixin's clamp defeats vanilla's own `!isBroken()` skip in `LivingEntity#collectEquipmentChanges`). Research Bench is structurally unaffected (damages items via direct `setDamageValue`, never `hurtAndBreak`). Adding the mixin was a deliberate, discussed decision — the user was walked through the real tradeoffs (fragility across MC updates, build-time cost, narrow scope) before choosing it over a lesser event-only alternative that would have left a real gap in armor coverage. `./gradlew build`/`test` green, whole-suite rebuild green, boot-tested clean (mixin applies with no refmap/apply errors). **Confirmed live** — the core mechanic works in a real client exactly as designed.

**Equipment Status HUD panel built and confirmed live, same session** (see the same decisions.md/classes entries) — a follow-up request once Unbreakable Equipment shipped: a floating left-edge panel showing a solid-color silhouette of each equipped slot (helmet/chestplate/leggings/boots/mainhand/offhand), tinted grey/yellow/orange/red by remaining durability, visible once anything drops to 25% or below (raised from an initial 10% after a live test misjudged a sword's real remaining % from the vanilla durability bar's color alone). This was real, first-of-its-kind rendering engineering for this project, and took three attempts to get right: a translucent `fill()` wash was visibly a flat background square (rejected on sight); real `BakedQuad`s drawn through a custom pipeline via a raw `MultiBufferSource.immediate().endBatch()` call had completely correct data every frame (confirmed via temporary debug logging) but never actually appeared on screen at all — even a trivial sanity-check quad through a 100%-vanilla pipeline didn't render, proving the bug was in *how* the draw was issued, not the item/tint logic; the real fix was submitting through `GuiGraphicsExtractor#submitGuiElementRenderState` (a NeoForge extension point) with a custom `GuiElementRenderState`, which feeds into the exact same deferred queue `fill()`/`item()` already use correctly. User's own call throughout: engineering cost wasn't the deciding factor as long as there was no real performance cost, and a corner-cut version (e.g. a plain colored status bar instead of a true masked silhouette) wasn't acceptable — "do it right, not half-assed." **Confirmed live** — correct layout and tint colors, no background square, matching the user's own reference mockup exactly.

**Repair GUI replaces vanilla's Anvil/Grindstone menu entirely, confirmed live 2026-10-07** (see [context/decisions.md](context/decisions.md), [context/classes/Repair.md](context/classes/Repair.md)) — another Unbreakable Equipment follow-up: since items no longer actually break, the user wanted a real way to restore them. New `repair` package: `RepairInteractionListener` cancels vanilla's own Anvil (any damage-state variant)/Grindstone interaction and opens `RepairStructureMenu` instead — one input slot plus the same 3-button funding pattern (`FundingOption.ON_HAND`/`MIX`/`GOLD_ONLY`) the crafting-structure tier upgrade already uses, reworded "Repair with Resources"/"...Resources and Gold"/"...Gold". The shared "buy a shortfall from the settlement economy at 3x local / 4x+transport from a neighbor" pricing logic was extracted out of `structure.StructureUpgradeFunding` into a new `structure.MarketPurchasing` so both features share it verbatim. Cost is proportional to missing durability (not flat), one material per `EquipmentTierLadder` tier given directly by the user rather than derived from each item's own randomized crafting recipe. Three real bugs found and fixed across live-test rounds: a layout bug where the menu's slot-layout `PLAYER_INV_Y` and the screen's button-layout copy of the same constant had drifted apart, so the inventory row rendered overlapping the buttons (fixed by making the menu the single public source of truth); Leather/Chainmail armor (Tiers 0-1) was being charged the *tool* ladder's Wood/Stone materials instead of its own (fixed — Tier 0 armor costs Leather, Tier 1 costs Iron Ingot as a stand-in since vanilla has no real "chainmail" material, the user's own choice); and items entirely outside the tier ladder (shields, bows, tridents, elytra, fishing rods) were flatly unrepairable with vanilla's menu now gone — fixed with a flat Iron Ingot generic fallback so nothing is left permanently unrepairable. Also fixed a cost-preview display bug (showed the raw registry id, "minecraft:leather", instead of the real item name). `./gradlew build`/`test` green throughout, whole-suite rebuild green. **Confirmed live** — "That seems to b working now."

**Expeditionist skill + full-screen Map, confirmed live 2026-10-07** (see [context/classes/Expeditionist.md](context/classes/Expeditionist.md), [context/classes/Map.md](context/classes/Map.md)) — a new Exploration-category skill (design doc Section 5's original placeholder, fully specified this session): XP for discovering Regions/Settlements (bonus for a genuinely new Region), gating the minimap's own visibility (level 5) and North indicator (level 10) — ownership of the minimap's view-radius scaling moved here from Cartographyr the same day, and all player-adjustable minimap zoom was removed entirely after a real live "tearing" bug (sampling radius exceeding the client's effective render distance) was root-caused and fixed. The deferred second half — the full-screen Map ("M", level 15), settlement dots (level 20), and Map zoom (level 25) — was built later the same day, and went through a real design correction: the first version live-sampled terrain like the minimap, which the user caught directly as contradicting their original spec ("I told you to NOT draw the map with live samples, and instead to store it locally on the client") — rebuilt on a new persisted `map.cache.TerrainCache` (a 2D palette-indexed grid, saved to disk per world/server, filled in passively as the player walks around, not just while the Map is open). Along the way: several real visual bugs (thick sampling-resolution stripes, unwanted vanilla-style contour shading, a literal non-uniform stretch, a render-distance clamp silently forcing a square view back onto a widescreen aspect, and — after the `TerrainCache` rewrite — a GPU-texture-resize bug that produced a tiled/repeating image, fixed by allocating one fixed-size canvas for the whole session instead of resizing it on zoom) were each found and fixed live; a waypoint auto-removal bug (comparing full 3D distance against a meaningless stored Y) was also found and fixed. Click-drag panning and a few UX corrections (scroll-zoom direction, "M" toggling closed as well as open) were added per direct live feedback. `./gradlew build`/`test` green throughout, whole-suite rebuild green. **Confirmed live** — Expeditionist XP/gating, and the full Map (terrain, settlement dots/tooltips, waypoint placement/removal/minimap-arrow, scroll-zoom, click-drag pan, "M" toggle) all work as specced.

**Expeditionist's XP curve halved at every level; Merchant XP gap closed for Settlement Shop purchases, 2026-10-08** (see [context/classes/MerchantListener.md](context/classes/MerchantListener.md)) — explicit user request to halve `expeditionistCurve()`'s per-level threshold (multiplier `60` → `30` in `Skills.java`, same `level^1.7` shape otherwise). Separately, a real report ("not gaining merchant xp for buying from a shop") turned out not to be a Lyfe-side bug: `merchant.MerchantListener#onTrade` only ever fires for NPC `TradeWithVillagerEvent`s, by design, and Yconomics' later player-shop feature was never wired to grant Merchant XP at all. Fixed on the Settlemynts side (not here) — see Settlemynts' own CLAUDE.md for `bridge.LyfeMerchantBridge`, its first-ever optional dependency on Lyfe. `./gradlew build` green in both repos.

**Gold pickaxe now mines Copper/Iron-tier ores, 2026-10-08** (see [context/classes/GatheringListener.md](context/classes/GatheringListener.md)) — real report: "I have a gold pickaxe and when I break copper ore it doesn't drop copper, but coal veins drop coal." Confirmed as real vanilla 26.1.2 behavior, not a Lyfe bug (extracted vanilla tags showed Gold ranked at Wood's own mining tier), but the user wanted it changed to match `EquipmentTierLadder`'s own ordering (Gold at Tier 4, above Copper/Stone/Iron). Fixed with a pure datapack override — `data/minecraft/tags/block/incorrect_for_gold_tool.json` — no Java code needed; Gold now mines exactly what Iron can (one tier below it), still can't mine Diamond-tier blocks. `./gradlew build` green.

**Bow and Crossbow added to the crafting/research system, 2026-10-08** (see [context/classes/CraftingOverhaul.md](context/classes/CraftingOverhaul.md)) — explicit user request: "add every kind of bow into the crafting system... normal bow can be tier 1, but maybe crossbow should be there until the iron equivalent." Unlike every other `EquipmentTierLadder` entry, vanilla has exactly one real item for each (no per-material bow variants exist), so each got a single fixed-tier generated recipe instead of a 7-tier family — Bow at Tier 1, Crossbow at Tier 3 (Iron's own tier). Flows through the existing crafting-structure/research-gate pipeline with no special-casing (`ServerRecipeStore`, `CraftingStructureMenu#computeCraftable`, `VanillaRecipeStripper` all gained a small third case alongside their existing tool/armor loops; `research.ResearchMenu` needed zero changes, same as armor before it). Deliberately not wired into Research Notes this pass (that pick assumes a per-tier item family, which doesn't hold here) — a clean, flagged follow-up. `./gradlew build`/`test` green. **Not yet live-tested.**

**Fishing Rod now repairs with Sticks instead of Iron Ingot, 2026-10-08** (see [context/classes/Repair.md](context/classes/Repair.md)) — explicit user request. Fishing Rod previously shared the Repair GUI's generic off-ladder fallback material (Iron Ingot) with every other non-tiered damageable item (shield, bow, trident, elytra). Carved out its own `RepairMaterials.FISHING_ROD` entry (Stick) — `fullEntryFor`/`scaledEntryFor` now take the actual `Item` (only consulted for the generic case) so this one item can be special-cased without touching the shared fallback for everything else. `./gradlew build`/`test` green. **Not yet live-tested.**

**Coin Purse tier stuck at 0 for Merchant leveled via shop purchases, fixed same day** (see [context/classes/MerchantListener.md](context/classes/MerchantListener.md)) — real follow-up report to the Merchant-XP-gap fix above: "leveled my merchant to level 4 by buying from a settlement plot shop and still have not received an upgraded coin purse." Root cause: that earlier fix only wired `LyfeMerchantBridge` to call `Lyfe.addXp`, never the tier-raise formula, which lived only inline inside `MerchantListener#onTrade` (NPC trades). Fixed by extracting that formula into a new public `MerchantListener.grantXpAndRaiseCoinPurseTier`, called by both `onTrade` and the bridge — shop purchases now raise Coin Purse tier exactly like a real NPC trade does. `./gradlew build`/`test` green in both repos. **Not yet live-tested.**

**Merchant price-bonus formula exposed for Settlement Shops, 2026-10-08** (see [context/classes/MerchantListener.md](context/classes/MerchantListener.md), [context/classes/Lyfe.md](context/classes/Lyfe.md)) — part of a suite-wide "unify buy/sell pricing" request (see Yconomics' own CLAUDE.md for the full feature). `MerchantListener#bonusFraction` made public and wrapped by a new `api.Lyfe#getMerchantPriceBonusFraction`, so Settlemynts can apply the exact same per-player bonus to Settlement Shop trades that vanilla NPC trades already get, instead of duplicating the formula. No behavior change for vanilla trades. `./gradlew build`/`test` green.

**Research Bench reskinned to a real vanilla lectern model, 2026-10-09** — real report: a player tried to craft a bookshelf and got a Research Bench instead. Root cause: the block reused vanilla's bookshelf texture on a plain cube (`cube_all` parent), making it visually indistinguishable from a real bookshelf while its own recipe (4 planks + 1 book, shapeless) was close enough to what a player expected for a bookshelf to cause the mix-up -- not a recipe conflict (vanilla's real bookshelf recipe, 6 planks + 3 books shaped, was untouched). Both the block model and item icon now point directly at `minecraft:block/lectern` instead; the old custom model files were deleted outright.

**`craft.ComponentGroups` widened to public; new `api.Lyfe#componentGroupMembers`, 2026-10-09** — for Settlemynts' new NPC plot crafting (a plot autonomously turning raw materials into finished goods -- see Settlemynts' own CLAUDE.md), which needs to resolve a generic ingredient group's membership (e.g. "Any Log") without any live player/menu involved. The group data itself (which items each group accepts) is unchanged, just made reachable from outside this package.

**Recallcinite Totem, Recallcraft skill, Recallcinite Stone Blueprint Type (Blueprynts-side), 2026-10-09** (see [context/classes/Recallcinite.md](context/classes/Recallcinite.md), [context/decisions.md](context/decisions.md)) — explicit user request: a permanent, hotbar-slot-0, undroppable item that replaces bed-based respawn. Quick right-click tap binds the player's current position (after a Yes/No confirm screen); holding right-click for a full 10 seconds recalls back to it, with a channel progress bar and ramping visual-only lightning from 5s onward. New `recallcinite.*` package, new `RECALLCRAFT_ID` skill (XP for binding/recalling, up to 20% cooldown reduction at level 50), new per-player `RecallciniteData` attachment (persisted, `copyOnDeath()`, deliberately not vanilla's own `ItemCooldowns` -- see the class doc for why). Cooldown is 60 minutes base, reduced to 40/35/30/25/20-by-Tier on a plot zoned Blueprynts' new `recallcinite_stone` type (no new cross-mod plumbing needed -- `api.Settlemynts#findPlotAt` already exposes both `zoneTypeId` and `tier`); binding there also boosts future Reincarnation XP by `5% * Tier`, read live at each death rather than frozen at bind time. Item is a recolored (dark purple/black, via a one-off Java recolor script) copy of vanilla's Totem of Undying model -- confirmed with the user this is what "gold statue for reincarnating" meant, since no such asset exists anywhere in this codebase. `./gradlew build`/`test` green in both Lyfe and Blueprynts, whole-suite rebuild + boot-smoke-test clean. **Confirmed live, 2026-10-09** after several real rounds of live-test-driven fixes (see context/decisions.md's full dated account) — pinned slot corrected to the rightmost hotbar slot (index 8, not 0); binding gated to real Settlemynts plots, including natural villages (needed a new `findPlotAt` fallback on the Settlemynts side, since natural-village plots were never discoverable through the existing player-founded-settlement scan at all); binding's cooldown removed entirely (it used to share the recall cooldown, which froze out both re-binding and recalling for up to an hour) with a once-per-settlement XP cap that resets on each recall instead; the bind-confirm screen's invisible text (a bare-RGB alpha=0 bug) fixed; a tooltip "Strength" readout and live cooldown countdown added; the real root cause of "can't do anything while on cooldown" traced to vanilla's own `ServerPlayerGameMode#useItem` skipping `Item#use` entirely while `ItemCooldowns#isOnCooldown` is true, so vanilla's cooldown system is no longer used for enforcement at all (a custom hotbar swipe overlay replaces its cosmetic role); and an attempted hold while unbound or on cooldown now fails fast instead of running the full 10-second channel (needed `getUseDuration` to shorten dynamically, which also surfaced and fixed a latent elapsed-time miscalculation in `onUseTick`/`releaseUsing`).

**Two real live-test bug fixes, 2026-10-11**: (1) Recallcinite Totem lost on death — see
[context/classes/Recallcinite.md](context/classes/Recallcinite.md)'s own section; its only
drop-protection was type-filtered to weapon/tool/torch/food in Reincarnation's own leveled slot
system, so the Totem itself was never actually covered and was simply dropped (and not re-granted)
on every death. Now has its own dedicated, Reincarnation-level-independent `LivingDeathEvent`/
`PlayerEvent.Clone` pair, same proven pattern as `reincarnation.ReincarnationListener`. (2) Locked
Chest Key attempts had no success/break feedback and a felt-too-high 50% break chance — see
[context/classes/Fishing.md](context/classes/Fishing.md)'s own section; now sends a real message
either way and break chance is down to 30%. `./gradlew build` green, whole-suite boot-smoke-tested
clean. **Neither re-confirmed live yet** (found via the same session that's still running).

**Repair grants Crafter XP (0-60%, scaled by how damaged the item was), 2026-10-10** (see
[context/classes/Repair.md](context/classes/Repair.md)'s own section) — explicit user request.
Crafter's own XP-per-craft turned out to be one flat constant regardless of item/tier, now exposed
as `craft.CrafterConstants#CRAFTER_XP_PER_CRAFT` and used by `repair.RepairFunding` as the "what
crafting this would grant" baseline a repair reward scales off; an off-ladder item (shield, trident,
elytra, fishing rod) gets nothing, since it was never craftable through this system to begin with.
Also closed a small pre-existing gap found along the way: Bow/Crossbow were silently falling into
that same "no crafting baseline" bucket despite being real craftable items with their own fixed
Tier 1/3 — fixed, they now grant repair XP too. `./gradlew build` green, whole-suite boot-smoke-
tested clean. **Not yet live-tested or deployed.**

**Quest-origin waypoint system added, 2026-10-10 — the new Myssions mod's design doc item 2** (see context/decisions.md) — a new standalone quest mod needed a way to show a player a vague "search this area" hint, and its own author initially assumed Cartographyr owned the minimap; corrected mid-conversation ("Lyfe owns the mini-map, not Cartographyr, right?") before any wrong-mod work started. The existing `map.ClientWaypointState` (the player's own manually-placed single pin) turned out to be purely client-side with no server/radius concept at all, so this needed real new capability here, not just exposing something that already existed: `api.Lyfe#setQuestWaypoint`/`#clearQuestWaypoint` (a new server-pushed `map.QuestWaypointPayload`/`ClientQuestWaypointState`, entirely separate from the manual pin, radius fully caller-controlled), rendered as a second-color arrow on the minimap (`MinimapOverlay`) and a translucent vague circle on the full Map screen (`map.client.MapScreen`, same per-row sqrt-based circle technique the minimap's own background fill already uses). Also added `api.Lyfe#grantKnowledgeFactors`/`#getKnownFactorCount`, letting another mod read/grant a player's `knowledge.PlayerKnowledge` completeness for an arbitrary `placeId` that never needs to correspond to a real Cartographyr entity (confirmed `PlayerKnowledge` never validates its key against Cartographyr's registry at all). `./gradlew build` green, whole-suite boot-smoke-tested clean alongside Myssions actually using it. **Never rendered in a live client** — see Myssions' own CLAUDE.md/context for the consuming side.

**General assist-marker kill-credit system, and the Huntsman skill, 2026-10-16** (see
[context/decisions.md](context/decisions.md)) -- the kill-assist/combat feature explicitly queued
("when you are done with the NPC menu overhaul") behind Settlemynts' NPC Menu overhaul, picked up
the same day that finished. New `combat.AssistTracker`: injuring a mob sets a 15-second assist
marker (`combat.AssistMarkers`, a non-persisted, non-synced `LivingEntity` attachment) for the
attacking player; on death, every player with a still-live marker gets equal credit, not just
whoever landed the killing blow -- exposed via `api.Lyfe#getAssistCredit` for Myssions' quest-kill
tracking to consume (see that mod's own CLAUDE.md for `bridge.LyfeAssistBridge`). New Huntsman skill
(`huntsman` package): a per-mob-type "Quarry Knowledge" kill count (`PlayerHuntsman`) leveled on a
doubling curve (`QuarryKnowledgeCurve`, pure and unit-tested -- 5 kills for level 1, double each
level after, Phantom starting at 1), each level adding +0.5 flat damage against that mob type on any
direct hit (a `LivingIncomingDamageEvent` listener) -- "not counting damage over time" needed no
special-casing at all, since gating on `event.getSource().getEntity() instanceof ServerPlayer` (the
same check `combat.CombatSkillListener`/`durability.UnbreakableToolListener` already use elsewhere
in this mod) already excludes DoT ticks for free, as they carry no live attacking entity at the
instant they're applied. Huntsman's own skill (flat 5 XP/level, no scaling, no rewards yet) gains 1
XP every time any Quarry Knowledge level increases. The progress HUD
(`huntsman.client.ClientHuntsmanBarState`/`HuntsmanBarOverlay`) is a line-for-line copy of
Researcher's own transient knowledge-bar visual style, per explicit request. `./gradlew build`/`test`
green, whole-suite (11 mods) boot-smoke-tested clean via `runServer` from Cartographyr. **Not yet
live-tested or deployed.**

**Rune tooltip fixed, 2026-10-17** -- real report: a found Rune's tooltip never said what it
actually does. `socket.RuneItem` never overrode `appendHoverText` at all (confirmed `socket.GemItem`
has the identical gap, not yet fixed); now shows "Socket into an item with an open socket" plus the
Rune's real fixed stat bonus from `socket.RuneCatalog`. `./gradlew build`/`test` green.

**Menu consolidation: K now opens Nuclyus's shared tabbed menu, same day** -- the new foundation mod
**Nuclyus** (see its own CLAUDE.md) owns the "K" keybind and the tab-bar host screen now; Lyfe's old
standalone `OPEN_SKILLS`/`OPEN_MAP` ("K"/"M") are gone, and `skill.client.SkillsScreen`/
`map.client.MapScreen` were deleted outright once ported. Lyfe contributes six tabs: **Character
Info** (max health/absorption/swim speed all read live off vanilla `Attributes.*`; max hunger/max
oxygen off the already-synced `PlayerHunger`/`PlayerAir`, zero new sync needed), **Skills** and
**Map** (direct, mechanical ports of the old screens), **Hunter's Journal** (turned on sync for
`PLAYER_HUNTSMAN`, previously server-only -- needed a real fix alongside it: mutating the object
`getData()` returns never triggered a resync on its own, the same bug class `PLAYER_SKILLS`/
`PLAYER_AIR` already had to fix once before), **Crafting Guide** (same `.sync()` fix for
`PLAYER_RESEARCH`, across 7 real mutation call sites; needed no new network payload at all --
`craft.EquipmentTierLadder`'s id/tier mappings are already pure, identical-both-sides static data),
and **Rune Codex** (genuinely new tracking -- a new `socket.PlayerDiscoveredRunes` attachment, a new
one-time login backfill scan, and a new one-shot payload for `ServerRunewordStore`'s rolled
Runeword sequences; "discovered" itself is a pure client-side derivation, never stored). `./gradlew
build`/`test` green, whole-suite (12 mods) rebuild green, `runServer` boot-smoke-tested clean.
**Not yet live-tested in a real client.**

**Three shared utilities extracted into Nuclyus, same day** (see Nuclyus's own CLAUDE.md/decisions.md)
-- pure behavior-preserving refactors, no public API changes here: `menu.client.SkillsTab`/
`RuneCodexTab`'s hand-rolled `wrapText` now call `nuclyus.client.TextWrap#wrap`; `craft.ServerRecipeStore`/
`cook.ServerFoodRecipeStore`/`socket.ServerRunewordStore` are now thin facades over
`nuclyus.server.PersistedServerStore`; `knowledge.ClientWritingRequest` and
`recallcinite.client.ClientRecallciniteState`'s bind-confirm flag now use
`nuclyus.request.ClientRequestSlot`. `./gradlew build`/`test` green, whole-suite (12 mods) rebuild
green, `runServer` boot-smoke-tested clean.

**Crafting Guide ingredient tooltip; Rune extraction now records Codex knowledge, 2026-10-17** (see
[context/decisions.md](context/decisions.md)) -- two real live-test follow-ups. The Crafting Guide
tab now shows a recipe's real ingredient cost as a hover tooltip (new `craft.RequestCraftingRecipesPayload`/
`CraftingRecipesPayload` round trip, since `ServerRecipeStore` is server-only data never synced on
its own). Separately, a real gap found and fixed: extracting a Rune with the Diamond Pry Bar
(`socket.ExtractingMenu`) hands it straight into the inventory without ever spawning a real
`ItemEntity`, so `socket.SocketDiscoveryListener`'s ground-pickup-only Rune Codex hook never saw it
-- fixed by calling its discovery-recording method directly from the extraction success path too.
`./gradlew build` green, whole-suite (12 mods) rebuild green, `runServer` boot-smoke-tested clean.
**Not yet re-confirmed live** for either fix.

**Gems now drop from mob kills, same chance as Runes, 2026-10-17** (see
[context/decisions.md](context/decisions.md)) -- new `socket.GemDropListener`, a direct copy of
`RuneDropListener`'s 1%/5% (Pillager) drop chance; previously the only way to ever obtain a Gem at
all was extracting one back out of gear it was already socketed into. Type rolls uniformly across
all 6 (no Runeword-style rarity concept applies to Gems); Quality gets a real first-pass rarity
curve (Chipped 50% down to Perfect 3%). `./gradlew build` green, whole-suite (12 mods) rebuild
green, `runServer` boot-smoke-tested clean. **Not yet live-tested.**

**50% chance of a Rune in the Sunken Treasure Bag/Locked Chest, 2026-10-17** (see
[context/decisions.md](context/decisions.md)) -- new `fishing.FixedLootContents#addRune`, called
from both `rollSunkenTreasure` and `rollLockedChest`, same worth-weighted rune pick every other
source already uses. `./gradlew build` green, whole-suite (12 mods) rebuild green, `runServer`
boot-smoke-tested clean. **Not yet live-tested.**

**Skill-granted max Health/Food/Air lowered from 3x to 2x vanilla base, 2026-10-17** (see
[context/decisions.md](context/decisions.md)) -- explicit user spec, "reduce the max health, food,
and air gained by skills from 30 -> 20." One consistent multiplier change across Heartiness/
Survivalist/Swimmer (all three already shared the identical "grows to Nx vanilla base" shape): max
Health 30 -> 20 hearts, max Food 30 -> 20 icons, max Air 45 -> 30 seconds (same 2x reduction, just a
different base unit). `./gradlew build` green, whole-suite (12 mods) rebuild green, `runServer`
boot-smoke-tested clean. **Not yet live-tested.**

**Each of the 30 Runes now has its own distinct icon, 2026-10-17** (see
[context/decisions.md](context/decisions.md)) -- same `CustomModelData`-select-model technique
`research.ResearchNoteItem` already uses; 30 generated textures (a shared stem plus a bit-selected
subset of 5 branch strokes per RuneId, guaranteed unique since 30 ordinals fit in 5 bits). Also
fixed a real gap: `RuneLootInjector`'s dynamic function bypassed `RuneItem#create` entirely, so a
chest-found Rune would have kept the old plain icon forever -- now routes through the same path
every other Rune source uses. `./gradlew build` green, whole-suite (12 mods) rebuild green,
`runServer` boot-smoke-tested clean. **Not yet live-tested** -- worth a real in-game check, since
`runServer` doesn't load client assets at all.

**Locked Chest unlock no longer silently reverts itself, 2026-10-17** (see
[context/decisions.md](context/decisions.md)) -- real report: "every time I unlock a fishing chest
it locks itself again immediately." `LockedChestUnlockListener` mutated the stacked-on `ItemStack`
in place but never explicitly wrote it back to its real `Slot`, unlike the carried Key (which was
already written back via `SlotAccess#set`) -- without that, vanilla's own click-handling could
finish the interaction by re-committing whatever stack it already had, silently discarding the
unlock. Now explicitly commits via `event.getSlot().set(stackedOn)`, same idiom
`LockedChestItem#overrideStackedOnOther`'s own `slot.set(...)` already uses. `./gradlew build`
green, whole-suite (12 mods) rebuild green, `runServer` boot-smoke-tested clean. **Not yet
live-tested.**

**Researching Bow/Crossbow said "nothing to learn," 2026-10-17** -- real root cause lived in
Nuclyus, not here: `craft.ServerRecipeStore`'s persisted file predated Bow/Crossbow being added to
its own `generate()` method, and `PersistedServerStore#loadOrGenerate` only ever regenerated on a
genuinely absent file, so an already-existing file just stayed missing those two entries forever.
See Nuclyus's own CLAUDE.md/decisions.md for the real (generic, all-stores) fix. `./gradlew build`
green here and in Nuclyus. **Not yet live-tested** -- only takes effect on a real server restart.

**Mana/Magician/Bo/Nature Staff/Spark of Life: large new feature planned and Slice 1 built,
2026-10-20** (see [context/design-document.md](context/design-document.md)'s new Section 24,
[context/decisions.md](context/decisions.md)) -- a full user-authored spec (Mana/ManaRegen stats
on every Player/NPC, Magic Find/Gold Find, a Magician skill mirroring Huntsman's per-sub-proficiency
meta-leveling, a Bo combat skill, a Spark of Life heal/damage spell cast from a new 5-tier Nature
Staff, 4 new Runes, a "Surviving Combat" trigger) was planned into 5 slices via a real research pass
(Huntsman's pattern, the Rune/Gem Attribute-based system's constraints, the crafting-tier
registration shapes, where gold/rune drops actually live) before any code was written -- see the
approved plan at `C:\Users\benja\.claude\plans\idempotent-floating-flamingo.md` for the full
remaining Slices 2-5. **Slice 1 (foundation) implemented and boot-tested the same day**: 4 new
custom Attributes (`registration.ModAttributes`) attached to every entity type with an
`AttributeSupplier` at all (no new cross-mod dependency needed); new `mana` package (`EntityMana`
attachment, `ManaListener` regen tick, `ManaNameplate`); new `combat.CombatState`/
`CombatStateTracker` for "Surviving Combat," generic to any `LivingEntity`; new player HUD
`mana.client.ManaOverlay` (a brand-new `GuiLayer`, drawn with plain filled squares -- no "blue
droplet" art exists yet, shipped functional-first per this project's own established precedent);
Settlemynts' `npc.NpcHealthBar` edited to append a Mana segment onto the same nameplate line (not a
second stacked line -- vanilla's nametag rendering has no real multi-line support, confirmed before
writing this). `./gradlew build`/`test` green in both repos, whole-suite (13 mods) rebuild +
`runServer` boot-smoke-test clean. **Not yet live-tested.**

**Nature Staff, Spark of Life, Magician, Bo, Guard spell-casting AI all built, same day** (see
[context/design-document.md](context/design-document.md)'s Section 24 for the full writeup,
[context/decisions.md](context/decisions.md)) -- Slices 2-4 of the approved plan, explicit
follow-up request ("do all the rest of the unfinished things for nature staff"). 5-tier Nature
Staff (new `craft.NatureStaffLadder`, its own small ladder -- no vanilla staff item exists at any
tier, so it can't reuse `EquipmentTierLadder.ToolType`'s id-resolution scheme), right-click-cast
Spark of Life (new `magician` package: `NatureStaffItem`/`SparkOfLifeProjectile`/
`SparkOfLifeCasting`/`PlayerSpellProficiency`/`SpellProficiencyCurve`/`SpellCooldowns`/
`MagicianListener`/`BoSkillListener`), two new skills (`MAGICIAN_ID`/`BO_ID`), and Guard NPC
spell-casting AI (Settlemynts' new `guardhouse.GuardSpellCastGoal`, reusing vanilla's own
`GoalSelector` priority-fallback instead of hand-written melee-fallback logic). **A real bug caught
before shipping**: the earlier Slice 1 edit to Settlemynts' `NpcHealthBar` referenced
`com.github.cerealklla.lyfe.api.Lyfe` directly behind only a runtime `ModList.isLoaded` check --
the exact "client-only type referenced from a common class" incident the root project's own
CLAUDE.md documents (a `NoClassDefFoundError` risk regardless of the guard). Fixed via a new
`bridge.LyfeManaBridge` on the Settlemynts side, matching every other Lyfe integration point's
established convention; the new NPC-casting work (`bridge.LyfeMagicianBridge`) was built with that
isolation from the start. `./gradlew build`/`test` green in both repos, whole-suite (13 mods)
rebuild + `runServer` boot-smoke-test clean. **Not yet live-tested.** Slice 5 (new Runes for the
4 new stats, Rune/Gem/Gold-drop-rate attacker-aware scaling) remains, deliberately deferred -- a
separate thread from Nature Staff itself, not requested this pass.

**Mana display moved onto Nuclyus's new generic floating stat-bar system, 2026-10-21** (see
Nuclyus's own CLAUDE.md/decisions.md for the full writeup) -- explicit user request for real
floating Health/Mana indicators that don't block a future NPC name. `mana.ManaNameplate` and
`api.Lyfe#manaNameplateLine` deleted outright, replaced by `mana.ManaStatBarProvider` registered
directly with `nuclyus.statbar.StatBarRegistry`. `./gradlew build` green, whole-suite (13 mods)
rebuild + `runServer` boot-smoke-test clean. **Not yet live-tested.**

**Companion Token built for Settlemynts' new Tavern Plot Type, 2026-10-31** (see
[context/decisions.md](context/decisions.md)) -- "hiring one of these NPCs will give the player a
companion summoning token, same concept to how Allays work." New `companion` package:
`CompanionTokenItem`/`CompanionTokenData` (deliberately *not* carrying Allay in a Bottle's
equip/gather item pair -- a hired NPC already has real equipment slots, so its gear is captured for
free as part of its own saved-state NBT), `SummonedCompanionOwner`/`CompanionDeathListener` (direct
mirrors of the Allay equivalents). New `summoning.EntityCapture`, extracted from `AllayCapture`/
`SummoningStoneData#capture` (turned out to be exact duplicates of each other -- both now delegate
here). `SummonDimensionChangeListener` gained a third `despawnCompanion` branch alongside its
existing mount/Allay ones, so this new summon type gets the same dimension-change dupe protection
for free. New `api.Lyfe#mintCompanionToken(ServerPlayer, LivingEntity, String)` takes the live hired
NPC directly and captures it itself, so Settlemynts' own `bridge.LyfeTavernBridge` never duplicates
that logic. `./gradlew build`/`test` green, whole-suite (14 mods) rebuild + `runServer`
boot-smoke-test clean. **Not yet live-tested** -- summon/dispel, the death-then-cooldown cycle, and
the dimension-change despawn path all still need a real playtest.

**Real bug fixed, 2026-11-14: Tavern Companion Token wasn't protected by Reincarnation like other
companions** (see [context/decisions.md](context/decisions.md),
[context/classes/Reincarnation.md](context/classes/Reincarnation.md)) -- real report, "the tavern
NPC was dropped when I died and should not have." `reincarnation.ItemClassification#isBoundCompanion`
only ever checked Allay in a Bottle/the Summoning Stone; `ModItems.COMPANION_TOKEN` (added a week
after that check was written) was never added. Fixed. `./gradlew build` green.

**Real bug fixed, 2026-11-17: a Runeword's `ON_HIT_DAMAGE_PROC` bypassed Terrytories' Friendly
combat immunity entirely** -- real report, a direct axe hit still injured (and cost reputation
against) a Guard in a settlement the player was Friendly with, even after Terrytories' own Guard-
identity fix (Build 445) shipped. Root cause: `socket.RunewordEffectListener#applyOnHit`'s
`ON_HIT_DAMAGE_PROC` case applied its proc damage via `level.damageSources().generic()` -- a damage
source with no attacking entity at all, so `terrytories.reputation.CombatReputationListener`'s
`event.getSource().getEntity() instanceof ServerPlayer` check could never recognize the proc as
player-caused, letting it land as real, un-blockable, un-penalized damage independently of the main
hit (which the Friendly check correctly zeroed). Fixed by attributing the proc to the attacker via
`damageSources().indirectMagic(attacker, attacker)` -- the exact convention `magician
.SpellEffects#DAMAGE_ENEMY_ORGANIC_LIFE` already established in this mod for "a player's gear causes
indirect damage." The same unattributed-`generic()` pattern existed in two more places in the same
file (`ON_DAMAGED_REFLECT`, `ON_KILL_EXPLOSION`) and was fixed identically for consistency, though
neither was the reported bug. Accepted minor side effect: a proc hit now also counts toward
`craft.ProficiencyDurabilityListener`/`combat.CombatSkillListener`'s weapon-XP/durability-wear
checks (neither distinguishes direct vs. indirect player-sourced damage except the Bo Staff case),
so a proc activation grants a little extra Axeman/Swordsman/Pikeman XP and durability wear on top of
the swing that triggered it -- a one-line, low-impact consequence of fixing the real bug correctly
rather than patching around it. `./gradlew build` green, whole-suite (17 mods) rebuild + `runServer`
boot-smoke-test clean. **Not yet live-tested.**

**"flint" removed from the Wood tier (Tier 0) crafting material pool, 2026-11-18** -- explicit user
request. `craft.MaterialPool#TIER_GENERIC_ITEMS`'s Tier 0 entry dropped `flint` (kept:
`stick`/`wheat_seeds`/`string`), lowering the combined generic items+groups tally one under its
10-entry budget. `./gradlew build`/`test` green.

**Chain Lightning, the second spell, built and deployed 2026-11-29** (see
[context/design-document.md](context/design-document.md) Section 29,
[context/classes/ChainLightning.md](context/classes/ChainLightning.md)) -- user answered the
2026-10-31 open questions and asked for build + deploy in one go. Instant strike on the crosshair
enemy, then 1 + mastery/5 bounces 0.5 s apart to the nearest enemy within 5 blocks, 5%/bounce falloff
floored at 60%, a new "Shocked" debuff (bounces prefer un-Shocked targets; a bounce onto a Shocked one
consumes it for +1 heart). Small particle arc + quiet local crackle, never vanilla lightning. Obtained
via a Tier 3+ Focus's existing rolled-spell slot. New spell-generic `magician.SpellCasting`
dispatcher (also fixes Focus always casting Spark of Life regardless of its rolled spell) and three new
`api.Lyfe` methods so Settlemynts' Guards cast any spell they hold. Unspecified points decided during
the build are listed in Section 29.3 for correction. 4 new unit tests (`ChainLightningMathTest`),
whole-suite rebuild + `runServer` boot-smoke-test clean. **Not yet live-tested.**

**Fireball, Spark Staff, Ember Staff; item Tier now affects every spell, 2026-11-29** (see
[context/design-document.md](context/design-document.md) Sections 30-31) -- third spell (gravity
fireball, Tier + 4 HP, 2 s burn, lights struck wood, never breaks blocks) plus two Nature Staff copies
(`craft.StaffKind`: Spark Staff -> Chain Lightning, Ember Staff -> Fireball) with their own recipes.
`SpellCasting#grantingTier` feeds every spell its granting item's Tier (staff or Focus, no assumed
minimum) -- fixes Spark of Life ignoring a Focus's Tier. NPCs now try mainhand then offhand spells.
Allay spell AI limited to Spark-of-Life items. Spell Aspects (Section 30) designed, not built.
`./gradlew build`/`test` green, whole-suite `runServer` boot-smoke-test clean. **Not yet live-tested.**

**Spell Aspects built, 2026-11-29** (see [context/design-document.md](context/design-document.md)
Section 30, 30.8 = build-time decisions; [context/classes/SpellAspects.md](context/classes/SpellAspects.md))
-- mastery-25 reset unlocks the next Aspect ("+N"); mixing page (click a spell in the Spells tab) with
slider/Wachspress pad and Save costs; every corner wired into Chain Lightning, Spark of Life (incl. new
Rejuvenation HoT buff and two-sided AoE) and Fireball (burn time, AoE). NPCs: Guards get fixed mastery
and a random locked mix (Settlemynts), Tavern Companions and Allays roll Aspects, gain mastery from
casting, and are mixed via a "Spells" button on their token/bottle screen; Companion Tokens now carry
that state between summons. 11 new unit tests. Whole-suite `runServer` boot-smoke-test clean. **Not
yet live-tested or deployed.**
