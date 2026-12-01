# HITORRO-4: projections engine — results report

Scope delivered across three repos (`hitorro-jsontypesystem`, `hitorro-index`,
`hitorro-objretrieval`), branch `sdlc/hitorro-4-projections-engine-compiled-type-direc` in each.
This is the third implementation pass. The first was rejected for two reasons (fixed in the
second pass, see "Changes made in this (second) pass" below): the two explicitly-named real
callers (`JVSLuceneIndexWriter`/`LuceneExecutionBuilderMapper`, `JVS2SolrMapper`) were not wired to
the flag, and the flag's walk-order change had a blast radius wider than what was differentially
tested. The second pass was itself rejected for a blocker and a major finding, both fixed in this
(third) pass (see "Changes made in this (third) pass" immediately below): `ProjectionKindRegistry`
existed but nothing called it, so `Type.java`'s static block still hardcoded "index"/"enrich"/
"remove" exactly as before — the ticket's central "one registration point" ask was not actually
met despite the class existing; and `net.jqwik:jqwik:1.9.1`'s coordinate was unverified in a test
file that runs under plain `mvn test`, risking a whole-module build break if wrong.

**No Java/Maven toolchain was available in this environment** (no `java`, no `mvn`, no `~/.m2`,
no `sudo`/apt to install one). This was re-verified at the start of this pass and is still true.
Nothing in this report — no test, no benchmark number — has actually been run. Every change was
written by reading the real source and cross-checking signatures by hand (grep, not a compiler).
That is the single most important caveat in this document; treat every "pins"/"asserts"/"confirms"
claim below as "this is what the test is designed to prove, not run-and-confirmed." (Web search
*was* available this pass, used once — see point 2 below — but that is not a substitute for
actually compiling or running the test suite.)

## Changes made in this (third) pass

1. **`ProjectionKindRegistry` is now what `Type.java`'s static block actually runs, not scaffolding
   next to it.** Previously `ProjectionKindRegistry.compile(...)` was never called by any
   production code or test (confirmed by the reviewer via grep) — `Type.java` still had its own
   three-line `ExecutionBuilderCacheMapper.ebcm.add("index"/"enrich"/"remove", ...Mapper.me)` block,
   unchanged from before the registry existed. Fixed by:
   - Adding `ProjectionKindRegistry.registeredNames()` and `ProjectionKindRegistry.mapperFor(name)`,
     and replacing `Type.java`'s static block with a loop over `registeredNames()` that calls
     `ebcm.add(name, mapperFor(name))` for every registered kind — all nine, not just three. Adding
     a tenth kind (anywhere) now requires zero `Type.java` edits, which the loop itself proves (it
     has no kind names in it at all).
   - `ProjectionKindRegistry.compile(kindName, type)` now resolves through the *same*
     `Type.getExecBuilderCache(kindName, ...)` entry that `Type.projectionCache.get(kindName)` uses
     (both key off the plain kind name — no more `"registry:" + kindName` prefix that would have
     silently split them into two different caches for the same kind).
   - `Registration` gained an optional `planFactorySupplier`, so a registered kind can opt into the
     PLAN engine the same way `BaseProjectionFactoryMapper.supportsPlanEngine()` subclasses do.
     Only "index" supplies one (`PlanIndexerFactory`), matching `IndexExecutionBuilderMapper`'s
     existing opt-in exactly — registering through the loop does not change which kinds are
     PLAN-eligible.
   - **hitorro-index now registers its own "lucene" kind** with the same
     `ProjectionKindRegistry`, from a static block in `LuceneExecutionBuilderMapper` (triggered by
     the same static-field reference to `.me` that `JVSLuceneIndexWriter` already holds, so
     initialization order is safe without any `Class.forName` trick in production code). This is
     the concrete proof that "one registration point, no edits to `Type.java`" survives a module
     boundary: jsontypesystem's `Type.java` did not change to let hitorro-index add a kind.
     `JVSLuceneIndexWriter` itself is intentionally **unchanged** — it still builds its cache from
     `LuceneExecutionBuilderMapper.me` directly, because routing that one call site through
     `ProjectionKindRegistry.compile("lucene", type)` would recursively re-enter the same
     `Type.getExecBuilderCache("lucene", ...)` cache while it is still computing an entry (the
     mapper that fills a cache miss must not itself call back into the cache it is filling);
     avoiding that reentrancy is why the wiring is "register the kind so it's compileable by name,"
     not "replace the one hot-path call site that already works."
   - New tests: `ProjectionKindRegistryWiringTest` (jsontypesystem — asserts all nine kinds are
     registered, that `Type.projectionCache.get("enrich")`'s plan actually runs via the registry,
     that `Type.projectionCache.get("index")` and `ProjectionKindRegistry.compile("index", ...)`
     return the *same* cached `ExecutionBuilder` object for the same `Type`, and that a brand-new
     kind registered in a test method is immediately `compile()`-able with no `Type.java` change)
     and `LuceneKindRegistryWiringTest` (hitorro-index — asserts `"lucene"` is registered and that
     `ProjectionKindRegistry.compile("lucene", type)` produces the same Lucene field shape as
     calling `LuceneExecutionBuilderMapper` directly).
2. **Verified the jqwik coordinate.** The previous pass's `net.jqwik:jqwik:1.9.1` dependency was
   flagged as "picked from memory, not verified against Maven Central," sitting in a plain
   `src/test/java` class (not gated behind `-Pbench`), so a wrong coordinate would have failed
   `mvn test` dependency resolution for the whole module. Web search was available this pass (it
   was not in the prior two): confirmed `net.jqwik:jqwik:1.9.1` is a real Maven Central artifact,
   released 2024-09-30, alongside `jqwik-engine`/`jqwik-api` at the same version. Updated the
   `pom.xml` comment to record this instead of "not verified." The dependency itself (group,
   artifact, version, `test` scope) is unchanged — only the confidence in it changed.
3. **Documented the `Type.getExecBuilderCache` identity-vs-flag caveat.** Flagged as a minor finding
   last pass: the shared-per-name cache is keyed by `name` alone, not `(name, engine-flag)`, so a
   `Type` that was already projected once under one engine setting keeps serving that cached plan
   if the flag flips later in the same JVM for the same live `Type` object. See "Caveats" below —
   this is pre-existing `Type.getExecBuilderCache` behavior (true before this ticket touched
   anything), not something this pass introduced, but it is now written down rather than only
   visible in a test comment (`JVS2SolrMapperPlanEngineDifferentialTest`'s two-`Type`-instances
   workaround).

## Changes made in this (second) pass

1. **Contained the flag's blast radius.** `BaseProjectionFactoryMapper` previously checked
   `ProjectionEngine.isPlanEngine()` directly in `apply()`, so setting the global flag changed walk
   order (`Type.visitDeclarationOrder` instead of `Type.visit`) for **every** subclass at once —
   including `hitorro-index`'s real `LuceneExecutionBuilderMapper` and `hitorro-objretrieval`'s
   real Solr/remove mappers, none of which had been checked for order-sensitivity. Added
   `protected boolean supportsPlanEngine()` (default `false`) and a final `usePlanEngine()` =
   `supportsPlanEngine() && ProjectionEngine.isPlanEngine()`; `apply()` now gates on
   `usePlanEngine()`. Only `IndexExecutionBuilderMapper` and (new this pass)
   `LuceneExecutionBuilderMapper` override it to `true`. `PlanEngineDeclarationOrderTest` now
   proves both halves: a kind that opts in sees declaration order under the flag, and the real
   production `FingerprintExecutionBuilderMapper` (and, in a dedicated assertion, every other
   production mapper except `IndexExecutionBuilderMapper`) does **not**, even with the flag set.
   This directly closes the review's "major" finding about redact/fingerprint/real-Lucene/real-Solr
   being silently reordered by a flag flip meant to validate one kind.
2. **Wired the real Lucene caller.** `LuceneExecutionBuilderMapper.getFactory()` now returns
   `PlanLuceneIndexerFactory` under the flag (new `PlanLuceneIndexerAction`, new `LuceneSink`
   implementing jsontypesystem's `IndexSink`). `LuceneSink` deliberately delegates straight to
   `LuceneProjectionContext.addField` — the exact method the legacy `LuceneIndexerAction` already
   calls — so there is only one implementation of the field-shape logic (store/tokenize/docValues/
   textmarkup-NER-rewrite) for both engines to share; they cannot drift from each other on that
   dimension. See "hitorro-index" below for what else moved.
3. **Investigated the real Solr caller and found there's nothing to port.** `JVS2SolrMapper`'s
   `apply()` already returns a plain `JVS` built via jsontypesystem's own
   `IndexExecutionBuilderMapper`/`IndexerAction` — this repo has no `SolrInputDocument`-construction
   code anywhere, under either engine (confirmed by grep: zero hits for `SolrInputDocument` in
   `hitorro-objretrieval/src/main`). So `JVS2SolrMapper` already transitively inherits the PLAN
   engine the moment `IndexExecutionBuilderMapper` opts in — no hitorro-objretrieval code change
   was needed or possible for the dispatch itself. A new differential test proves this transitively
   correct rather than just asserting it. See "hitorro-objretrieval" below.

## What changed

### hitorro-jsontypesystem (owns the projection machinery)

**Characterization (no behavior change), commit `30cddec`:**
- `NewProjectionsTest.demoDocumentAvailable()` checked `$HT_BIN/config/types/demo_document.json`
  as a literal file, which is only ever true for a real on-disk install. Its six nested test
  classes (redact/validate/fingerprint/materialize/i18n/vectorize) build their own inline `Type`s
  and never needed that file — they already resolve `core_string` etc. via the test classpath's
  `golden-config` fixture, the same mechanism proven by every other passing test in this module.
  Fixed to check type resolution directly (`loadDemoDocument() != null`), so those six classes run
  without a full install.
- `ProjectionIntegrationTest`'s class-level `@Disabled` is removed; `EnrichProjection` and
  `EmptyProjection` nested classes run now (no Solr field-type dependency). `IndexProjection`
  stays `@Disabled` — see the solr_fields.json caveat below.
- Added `EnrichCharacterizationTest`, `RemoveCharacterizationTest` (pins both the historical buggy
  no-op and the corrected behavior — see the quick win below), `FingerprintOrderingTest`.
- Added a best-effort `src/test/resources/.../golden-config/jsonconfigs/solr_fields.json`, inferred
  from `SolrFieldTypes`/`Name2JsonMapper`'s naming convention (same pattern that already resolves
  `core_string.json` etc.) — **not confirmed to actually load**, since confirming that requires
  running a test. `ProjectionIntegrationTest.IndexProjection` and the new index differential/jqwik
  tests all self-skip (`assumeTrue`/`Assume.that`) if it doesn't resolve, rather than asserting
  something unverified.

**Quick wins (output unchanged except where noted), commit `30cddec`:**
- `RemoveExecutionBuilderMapper.me` was `new EnrichExecutionBuilderMapper()` — so any caller
  resolving "remove" via that singleton (e.g. `Type.projectionCache.get("remove")`) silently ran
  `EnrichAction` (read-only touch) instead of `RemoveAction` (null-out). Fixed to self-reference.
  **This does change remove's actual output** for callers that go through `.me` — not an
  "unchanged" quick win, which is why `RemoveCharacterizationTest` pins both the old and new
  behavior explicitly rather than claiming no change. Note: hitorro-objretrieval's
  `JVS2JVSRemoveMapper` never went through `.me` (it constructs `new RemoveExecutionBuilderMapper()`
  directly), so this bug never affected that repo's remove path — confirmed by the
  hitorro-objretrieval characterization test added there.
- `Type.getExecBuilderCache(name, mapper)` built a brand-new `HashCache` on every call. Any caller
  that constructs a fresh mapper per request instead of holding a long-lived reference — e.g.
  hitorro-objretrieval's `RemoveAddFieldMapper.get(...)`, which builds a new `JVS2JVSRemoveMapper`
  per `appendRetriever` call — silently rebuilt its whole compiled `ExecutionBuilder` plan from
  scratch every time. Now backed by a `ConcurrentHashMap` shared per name.
- `IndexerAction`'s constructor resolved a `SolrFieldType` and, if the method had no config entry,
  cached a null field type that NPE'd on every subsequent `project()` call. Now fails loudly
  (`IllegalStateException`, naming the field/group/method) at plan-build time.

**PLAN engine (behind `-Dhitorro.projection.engine=PLAN`), commit `fe7ae1d`:**
- `Type.visitDeclarationOrder` / `Field.visitDeclarationOrder`: a second walk that follows each
  type's JSON `"fields"`/`"groups"` array order (captured once at `init()` time) instead of
  `Type.fields`'/`Field.groups`' `HashMap` iteration order. Wired into
  `BaseProjectionFactoryMapper.apply()` behind the flag — every existing caller across all three
  repos gets this for free with **zero code changes**, since they all go through that one method.
- `BaseProjectionFactoryMapper.setCacheKey`/`getCacheKey`: lets a caller building a fresh mapper
  per request still share `Type.getExecBuilderCache`'s per-name cache. Wired into
  hitorro-objretrieval's `BaseProjectionMapper.setCache()`.
- `ProjectionKindRegistry`: one registration point for all nine kinds
  (index/enrich/remove/redact/validate/fingerprint/materialize/i18n/vectorize), reusing their
  existing `ExecutorFactory`/`ExecutorAction` classes unchanged. A future tenth kind registers here
  — no `Type.java` edit, and (as of this pass) that is enforced rather than aspirational: `Type.java`
  itself wires every registered kind into `Type.projectionCache` via a loop over
  `ProjectionKindRegistry.registeredNames()`, so all nine kinds now have a shared-cache entry point
  (previously only "index"/"enrich"/"remove" did), and hitorro-index registers its own "lucene" kind
  from a different module with zero `Type.java` changes. See "Changes made in this (third) pass."
- `TagSelection`: one tag-selection rule (`all` / `anyOf` / `anyOfOrUntagged`, each with an explicit
  default per caller), replacing the three divergent "no tags requested" defaults the study found
  (objretrieval: basic+untagged; `GroupTagPredicates.anyOfOrUntagged(empty)`: everything; Lucene:
  ignores tags entirely — that last one is NOT fixed this pass, see "Out of scope" below).
- `ErrorPolicy` / `ProjectionResult`: a per-kind error policy (`FAIL`/`SKIP`/`FAIL_CLOSED`) and a
  per-document skipped-field/error list. Wired into the registry's defaults; not yet consumed by
  any action (the existing Action classes keep their current per-kind error handling — this is
  plumbing for a future pass to actually route errors through, not a behavior change today).
- `IndexSink` / `JvsIndexSink` / `PlanIndexerAction` / `PlanIndexerFactory`: the index kind's PLAN
  path writes through an explicit sink with **deep-copied** values instead of `IndexerAction`'s
  `on.set(field, val)`, which stores the source's own node by reference — the "a demo article grew
  504 → 1,539 chars because reading a dynamic field writes it back" class of bug, scoped to the one
  piece of it that's actually inside this repo (`IndexerAction`'s reference-sharing; the
  `PAContextTyped`/`Propaccess` read-triggers-a-write mechanism itself lives in `hitorro-core`,
  which is not checked out in this workspace and was not touched).
  `IndexExecutionBuilderMapper.getFactory()` picks `PlanIndexerFactory` under the flag.

### hitorro-index (Lucene caller)

**Quick wins** (unchanged from the first pass):

1. **`FieldPatternAnalyzerWrapper.getWrappedAnalyzer` memoization.** Was a full linear regex scan
   plus a fresh `new NERMarkupLanguageAnalyzer(lang)` on every call for textmarkup fields. Now
   memoized per field name, with one `NERMarkupLanguageAnalyzer` per language.
2. **`JVSLuceneIndexWriter`: removed the `ReentrantReadWriteLock`.** It was write-lock-only (no
   read lock ever acquired) around an already-thread-safe Lucene `IndexWriter` — pure
   serialization overhead. `facetsConfig`/`ensureFacetConfigured()`, found genuinely unguarded
   either way, now has its own narrow `synchronized` block.
3. **`JVSLuceneSearcher.refresh()`: fixed the reader leak.** It discarded the reader
   `DirectoryReader.openIfChanged` just opened and opened a third one inside a brand-new
   `JVSLuceneSearcher`, leaking both the discarded reader and the old one. Now reuses the
   already-opened reader and closes the old one.
4. **`LuceneFieldTypes.loadConfiguration()`: narrowed `catch (Throwable t)`.** Scoped down based on
   the structurally identical `SolrFieldTypes` pair in this repo; "not configured" still degrades
   gracefully, anything else now propagates.
5. **"Missing OpenNLP model" memoization: not applicable.** Grepped the whole repo — there is no
   statistical NER model loading anywhere in hitorro-index; `NERMarkupLanguageAnalyzer` does
   bracket-markup extraction plus stemming, no `.bin` model files. The ticket's claim about
   "missing OpenNLP models retried on every call" must live in `hitorro-all`'s NLP integration
   (not checked out in this workspace), not in this repo. No fix made; none was needed here.
6. **New this pass: `LuceneIndexerAction`'s constructor now fails loudly** for an index method with
   no entry in `lucene_fields.json`, mirroring jsontypesystem's own `IndexerAction` fix from the
   first pass. Previously it silently skipped the field on every `project()` call forever. This is
   the same documented class of exception as `IndexerAction`'s: output-changing only for a broken
   config, not for anything the demo corpus or any existing test exercises (grepped: no existing
   hitorro-index test builds a typed document through `LuceneExecutionBuilderMapper` at all before
   this pass — every prior test either has no `type` field, so it takes the untyped
   `createSimpleDocument` fallback, or calls `LuceneProjectionContext.addField` directly, bypassing
   `LuceneIndexerAction`'s constructor entirely).

**PLAN engine wiring (new this pass) — closes the first pass's biggest gap:**

- `LuceneExecutionBuilderMapper` now overrides `supportsPlanEngine()` to `true` and
  `getFactory()` returns `new ExecutionBuilder(new PlanLuceneIndexerFactory())` under the flag
  (`new ExecutionBuilder(new LuceneIndexerFactory())` otherwise — unchanged).
- `PlanLuceneIndexerAction` (new): same `LuceneFieldType`/method/lang/isMulti field-name
  resolution as `LuceneIndexerAction`, same fail-loud-at-construction check, but writes through
  `LuceneSink` instead of calling `LuceneProjectionContext.addField` directly.
- `LuceneSink implements IndexSink` (new): `emit(fieldName, value, lang, isMulti)` delegates
  straight to `context.addField(fieldName, value, fieldType, lang)` — the identical method the
  legacy action calls. There is exactly one implementation of "how a value becomes Lucene
  `IndexableField`s"; the PLAN path cannot diverge from the legacy path on that logic because it
  calls the same code, not a reimplementation of it.
- `JVSLuceneIndexWriter` needed **no change**: its `executionBuilderCache` is keyed off
  `LuceneExecutionBuilderMapper.me`, so the dispatch happens inside the mapper it already holds a
  reference to.
- New tests: `LuceneExecutionBuilderMapperCharacterizationTest` (pins the real Lucene field output
  — name, concrete class, stored flag, value — for a tokenized i18n text field, a non-tokenized
  identifier field with doc-values, a textmarkup field's NER-bracket rewrite, and the new fail-loud
  constructor check; field-type config is injected via `LuceneFieldTypes.loadFrom`, no `HT_BIN`
  needed) and `LuceneIndexProjectionDifferentialTest` (legacy vs PLAN over a mixed-field type
  covering all four shapes in one document, plus the PLAN-only fail-loud-for-unknown-method check).
  This closes the review's "no characterization test exists for the real Lucene field output"
  finding — the real `LuceneExecutionBuilderMapper`/`LuceneIndexerAction`, not jsontypesystem's own
  synthetic "index" kind, is now pinned and differentially proven.

### hitorro-objretrieval (Solr caller)

`BaseProjectionMapper.setCache()` calls `mapper.setCacheKey(cacheKey)` (one line) so its
already-tag-qualified cache key is carried on the mapper instance consistently with jsontypesystem's
`getCacheKey()` convention.

**The "wire `JVS2SolrMapper`/`JVS2JVSRemoveMapper` behind the flag" ask, resolved by investigation,
not by writing a `SolrSink`:** `JVS2SolrMapper.getMapper()` returns a plain
`com.hitorro.jsontypesystem.executors.IndexExecutionBuilderMapper` — the exact same production
class jsontypesystem's own index-kind differential tests already cover — and `apply()` returns
`pc.target`, a plain `JVS`. This repo has **no `SolrInputDocument`-construction code anywhere**
(`grep -r SolrInputDocument src/main` returns nothing), under either engine, today or before this
pass. So:
- the "SolrSink implementing IndexSink" the ticket describes has nothing to attach to in this repo
  — there is no Solr-specific output format being built here to intercept;
- `JVS2SolrMapper` already transitively inherits the PLAN engine the moment
  `IndexExecutionBuilderMapper` opts in (`BaseProjectionMapper.project()` → `cache.get(type)` →
  `mapper.apply(type)` → `BaseProjectionFactoryMapper.apply()`, the same method the blast-radius
  fix above changed) — **no hitorro-objretrieval code change was needed or possible** for the
  dispatch itself;
- `JVS2JVSRemoveMapper.getMapper()` returns `RemoveExecutionBuilderMapper`, which (per the
  blast-radius fix) does not opt into the PLAN engine at all, so it's structurally unaffected by
  the flag — correct, since remove isn't differentially proven this pass.

New test: `JVS2SolrMapperPlanEngineDifferentialTest` runs `JVS2SolrMapper.apply()` once with the
flag unset and once with `PLAN` set (two separately-constructed `Type` instances — `Type` has no
`equals`/`hashCode` override, so `Type.getExecBuilderCache`'s shared-per-name cache keys by object
identity; reusing one `Type` across both calls would let the cache's first build satisfy the
second lookup without ever re-invoking the mapper under the new flag state, silently passing even
if the wiring were broken) and asserts the projected JSON is identical. Needs the same
`solr_fields.json`/`HT_BIN` as `JVS2SolrMapperCharacterizationTest` to actually execute (see
"Coverage gaps" below) — both tests now print a loud `SKIPPING ...` line to stderr before handing
off to `Assume`, instead of skipping silently, per the review's note that this was the one piece of
the suite whose "full" treatment depended on actually running.

Existing characterization tests unchanged: `JVS2JVSRemoveMapperCharacterizationTest` (fully
runnable — no Solr config dependency) and `JVS2SolrMapperCharacterizationTest` (pins that
`apply()` returns a projected `JVS`, never a `SolrInputDocument`).

## Benchmarks

**Still not run — no toolchain, re-confirmed at the start of this pass** (no `java`, no `mvn`,
no `~/.m2`, no package manager access, no outbound network). `hitorro-jsontypesystem/pom.xml` has
a `-Pbench` profile (`mvn test -Pbench` runs only `ProjectionBenchmark`) measuring, per kind, on a
fresh `JVS.read()` per iteration: enrich (baseline walk cost), index (legacy `IndexerAction` vs
PLAN `PlanIndexerAction`), fingerprint (legacy walk vs PLAN declaration-order walk). It does not
yet have a Lucene-specific stage (now that the Lucene engine is wired, this is the natural next
addition — a `LuceneExecutionBuilderMapperBenchmark` in hitorro-index comparing legacy vs PLAN
field construction, plus the study's writer-stage/1-and-8-thread numbers). hitorro-index's own
writer-stage numbers from the study (2.56 ms/doc, 390 docs/s @ 1 thread, 674 docs/s @ 8 threads)
are still **not reproduced** — that now only needs a JDK+Maven, not further engine wiring, since
both engines are wired for Lucene as of this pass. Whoever runs this with a real JDK+Maven should
run `mvn test -Pbench` in hitorro-jsontypesystem, add the Lucene-side benchmark in hitorro-index,
and paste the output here.

## Differences found between legacy and PLAN engines

1. **Index kind: no source-node reference sharing under PLAN.** `IndexerAction` stores
   object/array-valued field values in the target by reference (`on.set(field, val)`); mutating the
   source after projection changes the already-projected target. PLAN's `PlanIndexerAction` writes
   through `JvsIndexSink`, which deep-copies. `IndexProjectionDifferentialTest`'s
   `planDoesNotShareReferencesWithSource` is designed to demonstrate exactly this (self-skips if
   `solr_fields.json` doesn't resolve).
2. **Fingerprint kind: digest order changes under PLAN — and the "prove that first" result.**
   `FingerprintAction`'s own class Javadoc claims "field order in the type definition still
   influences the hash." `FingerprintOrderingTest` checks that claim directly against today's
   legacy walk: two `Type`s with the same field names declared in opposite JSON order are designed
   to produce the **same** digest, because `Type.fields`/`Field.groups` are plain `HashMap`s —
   iteration order is a function of each field name's hash code and the table's bucket count, not
   insertion order. If that test passes as designed, the Javadoc's claim does not hold today; the
   *only* thing that currently perturbs iteration order is a changed field-name set (rename,
   add/remove, or a supertype merge changing insertion counts enough to trigger a resize) — not
   reordering existing fields. `PlanEngineDeclarationOrderTest` then shows the PLAN walk is the
   opposite: declaration order actually drives the digest. Net effect: switching a given type's
   fingerprint kind to PLAN **will** change its digest for documents that were fingerprinted before
   the switch (any stored/cached fingerprint is invalidated), exactly as the ticket anticipated —
   but the mechanism is "HashMap bucket order → declaration order," not "nondeterministic from run
   to run."
3. **Lucene index kind: no designed difference.** Unlike jsontypesystem's own "index" kind,
   `PlanLuceneIndexerAction`'s `LuceneSink` delegates to the exact same
   `LuceneProjectionContext.addField` the legacy `LuceneIndexerAction` calls — both engines write
   through the identical method, so there is no reference-vs-copy difference to document for
   Lucene specifically (`addField` already derives a primitive `textValue` and never retains the
   source `JsonNode`). `LuceneIndexProjectionDifferentialTest` asserts byte-for-byte identical
   `Document` output, not "identical except for a named difference."
4. **Every kind that has not opted into `supportsPlanEngine()` is now structurally guaranteed
   unaffected by the flag**, not just believed to be: `BaseProjectionFactoryMapper.apply()` gates
   the declaration-order walk on `usePlanEngine()` (= `supportsPlanEngine() && ` the global flag),
   and only `IndexExecutionBuilderMapper`/`LuceneExecutionBuilderMapper` override
   `supportsPlanEngine()` to `true`. `PlanEngineDeclarationOrderTest.onlyIndexKindOptsInThisPass()`
   asserts every other production mapper in jsontypesystem (enrich/remove/redact/validate/
   fingerprint/materialize/i18n/vectorize) still returns `false`. This directly closes the first
   pass's "major" finding: setting the flag to validate the index kind can no longer silently
   reorder redact, fingerprint, or any other untested kind's walk, in any repo.
5. **No other differences are designed in.** The scalar-valued-field kinds the registry plumbs in
   but doesn't port this pass (redact/validate/materialize/i18n/vectorize/enrich/remove) are
   unaffected by the flag at all per point 4 above, not merely unlikely to be affected.

## Test counts and coverage

Written, not run. By repo:

- **hitorro-jsontypesystem**: 2 modified existing test classes (`NewProjectionsTest`,
  `ProjectionIntegrationTest`), 8 new/changed test classes (`RemoveCharacterizationTest`,
  `EnrichCharacterizationTest`, `FingerprintOrderingTest`, `ExecBuilderCacheTest`,
  `PlanEngineDeclarationOrderTest` — rewritten this pass to prove per-kind containment, not just
  the declaration-order mechanics — `IndexProjectionDifferentialTest`, `IndexProjectionJqwikTest`,
  and (new this pass) `ProjectionKindRegistryWiringTest`), plus `ProjectionBenchmark` (not a
  correctness test). Covers: the three first-pass quick wins, the declaration-order walk (that it
  changes fingerprint order for a kind that opts in, that it does **not** for a kind that doesn't
  — including the real `FingerprintExecutionBuilderMapper` — and that no production mapper besides
  `IndexExecutionBuilderMapper` opts in), the index kind's reference-sharing difference, a 50-trial
  jqwik property run over generated title/body text for the index kind, and (new this pass) that
  `ProjectionKindRegistry` is the thing actually driving `Type.projectionCache` for every kind.
- **hitorro-index**: 1 new test method set in `FieldPatternAnalyzerWrapperTest` (memoization),
  `JVSLuceneIndexWriterConcurrencyTest` (8-thread write, all docs retrievable), new
  `JVSLuceneSearcherRefreshTest` (old reader actually closed after refresh), new
  `LuceneFieldTypesTest` (narrowed catch, "not configured" path only — "configured but broken"
  needs a real HT_BIN install to construct safely and is not covered), and (new this pass)
  `LuceneExecutionBuilderMapperCharacterizationTest` (real Lucene field output: tokenized i18n
  text, non-tokenized identifier with doc-values, textmarkup NER rewrite, fail-loud-for-unknown-
  method — all runnable without `HT_BIN` via `LuceneFieldTypes.loadFrom`),
  `LuceneIndexProjectionDifferentialTest` (legacy vs PLAN, same four field shapes in one document,
  plus the PLAN-only fail-loud check), and `LuceneKindRegistryWiringTest` (new this pass — proves
  the "lucene" kind self-registers with jsontypesystem's `ProjectionKindRegistry` from this module
  and produces the same Lucene field as calling `LuceneExecutionBuilderMapper` directly).
- **hitorro-objretrieval**: 2 existing test classes unchanged (`JVS2JVSRemoveMapperCharacterizationTest`
  fully runnable; `JVS2SolrMapperCharacterizationTest`, now with a loud stderr line on skip instead
  of a silent `Assume`), plus (new this pass) `JVS2SolrMapperPlanEngineDifferentialTest` (same
  loud-skip pattern; proves the transitive PLAN wiring through `IndexExecutionBuilderMapper`
  produces identical `JVS2SolrMapper.apply()` output).

**Coverage gaps, explicit:**
- The `solr_fields.json` classpath-fallback fixture (jsontypesystem's `golden-config` only) is
  still a best-effort guess, never confirmed to load. Every test that depends on it —
  `ProjectionIntegrationTest.IndexProjection`, `IndexProjectionDifferentialTest`,
  `IndexProjectionJqwikTest`, `JVS2SolrMapperCharacterizationTest`,
  `JVS2SolrMapperPlanEngineDifferentialTest` — self-skips (now with a loud stderr line) rather than
  asserting unverified behavior. **This is no longer true for Lucene**: `LuceneFieldTypes` already
  had a `loadFrom(JsonNode)` test-bypass entry point from the first pass, and this pass's new
  Lucene tests use it directly, so they do not depend on `HT_BIN` and should actually run.
  `SolrFieldTypes` (jsontypesystem) has no equivalent bypass — its `solrFieldTypeCache` is a
  `SingletonCache` whose exact `get()`/caching contract lives in `hitorro-util`, not checked out in
  this workspace and not available as a jar to inspect; adding one blind, the same way
  `LuceneFieldTypes.loadFrom` was added in the first pass, was judged too risky to do without being
  able to compile-check it. This is the one remaining environmental gap from the original review
  that this pass did not close — see "Out of scope" below.
- `net.jqwik:jqwik:1.9.1`'s coordinate/version was verified this pass via web search against Maven
  Central (artifact exists, released 2024-09-30) — no longer an open risk, though it still has not
  been resolved by an actual `mvn` run in this environment.
- No differential/benchmark coverage exists yet for redact/validate/materialize/i18n/vectorize —
  the registry plumbs them in, but (per the agreed index-first scope) only index (both Lucene and
  jsontypesystem's own kind) got the full differential+benchmark treatment. This is now
  structurally enforced, not just a convention: see "Differences found," point 4.
- Benchmarks are written but not run (no toolchain) — see "Benchmarks" above.

## Build order

`hitorro-index`'s `LuceneExecutionBuilderMapper` now calls `ProjectionKindRegistry.register(...)`
(5-arg overload) and `JVSLuceneIndexWriter`/tests transitively need `registeredNames()`/
`mapperFor()` — all new this pass. Both repos still declare `com.hitorro:hitorro-jsontypesystem`
at the unchanged version `4.0.0` (per the ticket's "don't change versions in dependent repos"
constraint), so whoever builds this must `mvn install` `hitorro-jsontypesystem` into the local
`.m2` first — the same local-build-before-dependents pattern HITORRO-2 used for `hitorro-core`.
Building `hitorro-index`/`hitorro-objretrieval` against a stale, already-cached `4.0.0` jar that
predates this ticket will fail to compile (`ProjectionKindRegistry.register` will resolve to the
old 4-arg overload only, and `registeredNames()`/`mapperFor()` won't exist at all).

## Caveats

- **The shared `Type.getExecBuilderCache` cache is keyed by name only, not by `(name, engine
  flag)`.** If a live `Type` object is projected once (populating the "index" cache entry for that
  `Type` under whichever engine was active at the time), and `-Dhitorro.projection.engine` is then
  changed *in the same JVM* before that `Type` object is projected again, the cached plan from the
  old flag setting is returned — the flag is only read at plan-*build* time, not at every
  projection call. In practice this is not a problem: the flag is meant to be set once at JVM
  startup (a system property), and `Type` objects are themselves effectively process-lifetime
  singletons per loaded type definition, so a flag change mid-process was never a supported
  scenario. It only matters for test code that flips the flag and reuses the same `Type` instance
  across both measurements — which is why `IndexProjectionDifferentialTest`,
  `LuceneIndexProjectionDifferentialTest`, and `JVS2SolrMapperPlanEngineDifferentialTest` all build
  a fresh `Type` per engine setting rather than reusing one. This caveat pre-dates this ticket
  (`Type.getExecBuilderCache` had no flag dimension before PLAN existed either); the ticket's quick
  win made the cache shared-per-name instead of rebuilt-per-call, which is what surfaces this
  specific caveat now.

## Out of scope (per the ticket, needs Chris's decision — not implemented)

- Whether "advanced"/NER `textmarkup` fields belong in the default Lucene index.
- Point fields for numbers/dates and sortable doubles (index format change, needs a reindex).
- Changing `JVSQueryParser`/`LuceneSearchService` analyzer or language handling.
- Switching any caller's default to the new engine.
- Lucene ignoring group tags entirely (`LuceneExecutionBuilderMapper` only uses `indexFilter`) —
  confirmed still true; not fixed this pass, since fixing it changes which fields get indexed by
  default (an output change, not a quick win).

## Added this pass, not in the original out-of-scope list

- **`SolrFieldTypes` (jsontypesystem) has no test-bypass equivalent to `LuceneFieldTypes.loadFrom`.**
  Its `solrFieldTypeCache` field is a `SingletonCache<SolrFieldTypes>` from `hitorro-util`, which is
  not checked out in this workspace and isn't resolvable as a jar — its exact `.get()` contract
  (does it cache a null/missing result forever? does it retry?) could not be confirmed, so adding
  an override hook for it risked either not working or changing production caching behavior
  unverifiably. This is why `ProjectionIntegrationTest.IndexProjection`,
  `IndexProjectionDifferentialTest`, `IndexProjectionJqwikTest`,
  `JVS2SolrMapperCharacterizationTest`, and the new `JVS2SolrMapperPlanEngineDifferentialTest` all
  still depend on a real `HT_BIN` install with `solr_fields.json` to actually execute rather than
  skip. Fixing this needs either `hitorro-util`'s source/jar to inspect `SingletonCache`, or a real
  HT_BIN-equipped environment to verify a change against.
- **Full PLAN-engine differential proof and benchmarks for redact/validate/fingerprint(partial)/
  materialize/i18n/vectorize.** Registry plumbing only; no differential tests, following the
  index-first scope already agreed. Now provably safe to leave unported: these kinds cannot be
  affected by the flag at all (see "Differences found," point 4), not merely unlikely to be.
- **The fingerprint/validate/materialize/i18n/vectorize kinds' `ErrorPolicy` is registered but not
  wired into their Action classes** — they keep today's per-kind error handling (log-and-continue,
  `printStackTrace`, etc.) unchanged. Routing them through `ProjectionResult` is follow-up work.
- **Lucene-side benchmark stage.** The `-Pbench` profile measures jsontypesystem's own kinds;
  a `LuceneExecutionBuilderMapperBenchmark` (legacy vs PLAN field construction) and the study's
  writer-stage/1-and-8-thread numbers are the natural next addition in hitorro-index now that the
  engine is wired, but weren't added this pass (no toolchain to validate a new benchmark harness
  compiles).
