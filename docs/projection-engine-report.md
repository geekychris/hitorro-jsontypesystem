# HITORRO-4: projections engine — results report

Scope delivered this pass, across three repos (`hitorro-jsontypesystem`, `hitorro-index`,
`hitorro-objretrieval`), branch `sdlc/hitorro-4-projections-engine-compiled-type-direc` in each.

**No Java/Maven toolchain was available in this environment** (no `java`, no `mvn`, no `~/.m2`,
no `sudo`/apt to install one, no outbound network to fetch a JDK). Nothing in this report — no
test, no benchmark number — has actually been run. Every change was written by reading the real
source and cross-checking signatures by hand (grep, not a compiler). That is the single most
important caveat in this document; treat every "pins"/"asserts"/"confirms" claim below as "this is
what the test is designed to prove, not run-and-confirmed."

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
  — no `Type.java` edit. (Note: today only "index"/"enrich"/"remove" are wired into
  `Type.projectionCache` at all — the other six have never had a shared-cache entry point before
  this registry.)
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

Commits `902de3b`, `3d4ec4d`, `961f734`, `616296c`. All self-contained quick wins — **none of
these wire the new jsontypesystem engine in**; that integration (a `LuceneSink` implementing
`IndexSink`, `JVSLuceneIndexWriter` dispatching on the flag, a Lucene-side differential test) is
explicitly deferred, not attempted this pass. Reason: `LuceneIndexerAction`/`LuceneProjectionContext`
build real Lucene `IndexableField`s through a fair amount of field-type-specific logic I did not
have a way to compile-check; doing that integration blind, on top of everything else in this pass,
was a worse risk/value trade than shipping the four independent fixes below cleanly. Declaration
order and the shared-plan-cache, however, already apply to hitorro-index automatically once it
depends on the new jsontypesystem jar — no hitorro-index code change needed for those two.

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

### hitorro-objretrieval (Solr caller)

Commit `e19dcea`. `BaseProjectionMapper.setCache()` now calls `mapper.setCacheKey(cacheKey)`
(one line) so its already-tag-qualified cache key is carried on the mapper instance consistently
with the new jsontypesystem `getCacheKey()` convention. Two new characterization tests:
`JVS2JVSRemoveMapperCharacterizationTest` (fully runnable — no Solr config dependency; also
confirms the `.me` singleton bug never reached this repo's remove path, since
`JVS2JVSRemoveMapper.getMapper()` constructs `RemoveExecutionBuilderMapper` directly) and
`JVS2SolrMapperCharacterizationTest` (pins that `apply()` returns a projected `JVS` — never a
`SolrInputDocument`, there is no Solr-document conversion anywhere in this repo today — and
self-skips if `solr_fields.json` doesn't resolve, same reasoning as the jsontypesystem index
tests). `JVS2SolrMapper`/`JVS2JVSRemoveMapper`/`FixupRetriever`'s own PLAN-engine wiring (a
`SolrSink` implementing `IndexSink`) is deferred for the same reason as hitorro-index's.

## Benchmarks

**Not run — no toolchain.** `hitorro-jsontypesystem/pom.xml` gained a `-Pbench` profile
(`mvn test -Pbench` runs only `ProjectionBenchmark`, excluded from the default `*Test.java`
includes by name) measuring, per kind, on a fresh `JVS.read()` per iteration: enrich (baseline walk
cost), index (legacy `IndexerAction` vs PLAN `PlanIndexerAction`), fingerprint (legacy walk vs PLAN
declaration-order walk). It prints microseconds/op; it does not assert thresholds, since hardware
varies. hitorro-index's own writer-stage/8-thread benchmark numbers from the study (2.56 ms/doc,
390 docs/s @ 1 thread, 674 docs/s @ 8 threads) are **not reproduced** — that requires the deferred
Lucene engine wiring (item above). Whoever runs this with a real JDK+Maven should run
`mvn test -Pbench` in hitorro-jsontypesystem and paste the output here.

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
3. **No other differences are designed in.** Scalar-valued fields, redact/validate/materialize/i18n/
   vectorize/enrich/remove kinds: the PLAN engine changes only field/group *walk order* (via
   `Type.visitDeclarationOrder`) and *which cache entry* a plan lives in (shared-by-name, already
   true for both engines after the quick win) — it does not change any Action class's logic for
   those seven kinds. Only fingerprint (order-sensitive by design) and index (the one explicit
   output rewrite) have a designed difference.

## Test counts and coverage

Written, not run. By repo:

- **hitorro-jsontypesystem**: 2 modified existing test classes (`NewProjectionsTest`,
  `ProjectionIntegrationTest`), 7 new test classes (`RemoveCharacterizationTest`,
  `EnrichCharacterizationTest`, `FingerprintOrderingTest`, `ExecBuilderCacheTest`,
  `PlanEngineDeclarationOrderTest`, `IndexProjectionDifferentialTest`, `IndexProjectionJqwikTest`),
  plus `ProjectionBenchmark` (not a correctness test). Covers: the three quick wins, the
  declaration-order walk (both that it changes fingerprint order under PLAN and that it doesn't
  under legacy), the index kind's reference-sharing difference, and a 50-trial jqwik property run
  over generated title/body text for the index kind.
- **hitorro-index**: 1 new test method set in `FieldPatternAnalyzerWrapperTest` (memoization),
  `JVSLuceneIndexWriterConcurrencyTest` (8-thread write, all docs retrievable), new
  `JVSLuceneSearcherRefreshTest` (old reader actually closed after refresh), new
  `LuceneFieldTypesTest` (narrowed catch, "not configured" path only — "configured but broken"
  needs a real HT_BIN install to construct safely and is not covered).
- **hitorro-objretrieval**: 2 new test classes (`JVS2JVSRemoveMapperCharacterizationTest` fully
  runnable; `JVS2SolrMapperCharacterizationTest` self-skips without `solr_fields.json`/HT_BIN).

**Coverage gaps, explicit:**
- The `solr_fields.json`/`lucene_fields.json` classpath-fallback fixture location is a best-effort
  guess (matched against the one proven-working example, `golden-config/types/core_string.json`),
  never confirmed to load. Every test that depends on it self-skips rather than asserting
  unverified behavior; `ProjectionIntegrationTest.IndexProjection` stays `@Disabled` for the same
  reason.
- `net.jqwik:jqwik:1.9.1`'s coordinate/version is from memory, not verified against Maven Central
  (no network here).
- No differential/benchmark coverage exists yet for redact/validate/materialize/i18n/vectorize —
  the registry plumbs them in, but (per the agreed index-first scope) only index got the full
  differential+benchmark treatment this pass.
- hitorro-index's Lucene engine wiring and hitorro-objretrieval's Solr engine wiring (the actual
  `LuceneSink`/`SolrSink` implementing `IndexSink`, dispatched from `JVSLuceneIndexWriter`/
  `JVS2SolrMapper` on the flag) are not implemented — see "Out of scope," item added this pass.

## Out of scope (per the ticket, needs Chris's decision — not implemented)

- Whether "advanced"/NER `textmarkup` fields belong in the default Lucene index.
- Point fields for numbers/dates and sortable doubles (index format change, needs a reindex).
- Changing `JVSQueryParser`/`LuceneSearchService` analyzer or language handling.
- Switching any caller's default to the new engine.
- Lucene ignoring group tags entirely (`LuceneExecutionBuilderMapper` only uses `indexFilter`) —
  confirmed still true; not fixed this pass, since fixing it changes which fields get indexed by
  default (an output change, not a quick win).

## Added this pass, not in the original out-of-scope list

- **hitorro-index's `LuceneSink`/engine wiring into `JVSLuceneIndexWriter`, and
  hitorro-objretrieval's `SolrSink`/engine wiring into `JVS2SolrMapper`/`JVS2JVSRemoveMapper`.**
  The ticket asked for these; they are deferred, not implemented, because doing them without any
  way to compile-check the result — on top of `LuceneIndexerAction`/`LuceneProjectionContext`'s
  real Lucene field-construction logic, which I read but did not have the confidence to rewrite
  blind — was a worse risk than shipping the independent quick wins cleanly. This is the single
  biggest remaining piece of the ticket.
- **Full PLAN-engine differential proof and benchmarks for redact/validate/fingerprint(partial)/
  materialize/i18n/vectorize.** Registry plumbing only; no differential tests, following the
  index-first scope already agreed for this pass.
- **The fingerprint/validate/materialize/i18n/vectorize kinds' `ErrorPolicy` is registered but not
  wired into their Action classes** — they keep today's per-kind error handling (log-and-continue,
  `printStackTrace`, etc.) unchanged. Routing them through `ProjectionResult` is follow-up work.
