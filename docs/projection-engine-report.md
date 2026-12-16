# HITORRO-72: the other eight kinds on the PLAN engine

HITORRO-4 took the index kind through the whole sequence and left the other eight with generic
plumbing. HITORRO-72 finishes them: **enrich, remove, redact, validate, fingerprint, materialize,
i18n and vectorize now run on PLAN, behind `-Dhitorro.projection.engine=PLAN` for the two objretrieval
entry points and explicitly through `ProjectionRunner` for everything else.** Without the flag every
existing caller takes the legacy code path unchanged. Branch `sdlc/hitorro-72-projection-engine-finish-plan-for-enr`
in hitorro-jsontypesystem (base `3f6dfa6`) and hitorro-objretrieval (base `67a05e2`); hitorro-index needed
no change (base `333d559`; its 107 tests pass with and without the flag).

## How a kind is on PLAN now

- **Registered once by name:** `ProjectionKindRegistry.registerPlan(new PlanKind(name, groupSelector,
  actionFactory, errorPolicy, walkOrder, defaultTags, requiredOutputs[, finisher]))`. All nine kinds
  (index + the eight) are registered that way at the bottom of `ProjectionKindRegistry`.
- **One generic factory:** `PlanExecutorFactory` adapts any list of kinds to the existing
  `ExecutionBuilder`/`ExecutionNode` tree and applies each kind's error policy. There is no
  per-kind `ExecutorFactory` or `BaseProjectionFactoryMapper` subclass on the PLAN path, no edit to
  `Type` (it has no static block any more), and no new field on `ProjectionContext`: outputs live on
  `PlanProjectionContext`, a subclass (`ProjectionKindRegistryPlanTest` checks all three by reflection
  and source).
- **Explicit outputs (`PlanOutputs`):** `TargetWriter` (i18n, materialize, vectorize; index through
  `IndexSink`), `SourceEditor` (enrich, remove, redact), `ViolationCollector` (validate),
  `FingerprintCollector` (fingerprint, legacy byte layout). Everything written is a copy.
  A kind that needs an output the caller did not supply is refused before the walk starts.
- **Entry point:** `ProjectionRunner.run(kind, type, source, outputs, tags)` and
  `runFused(kinds, ...)`. It ignores the flag. Plans are compiled with `Type.visitDeclarationOrder`
  into the runner's own cache, keyed by the kinds, the tag selection and the type.
- **Legacy entry points:** `JVS2JVSEnrichMapper.apply` and `JVS2JVSRemoveMapper.apply` (so also
  `RemoveAddFieldMapper` and `FixupRetriever`) branch on the flag; signatures unchanged.

## Per-kind status

| Kind | Selects groups named | Error policy | Output | Differential test | Differences from legacy |
|---|---|---|---|---|---|
| index | `index` | FAIL | target (`IndexSink`) | `IndexProjectionDifferentialTest` (HITORRO-4) + fused tests | copies; FAIL on a malformed MLS entry where legacy logs and goes on |
| enrich | `enrich` | SKIP | source editor (optional) | `EnrichPlanDifferentialTest` (demo + 60 jqwik) | no editor: reads a snapshot, source untouched |
| remove | `enrich` (legacy's selector, kept) | SKIP | source editor (required) | `RemovePlanDifferentialTest` | none |
| redact | `redact` | FAIL_CLOSED | source editor (required) | `RedactPlanDifferentialTest`, `RedactFailClosedTest`, `RedactPlanAtomicityTest` | two-phase; any failure masks every selected path |
| validate | `validate` | SKIP (path errors become ERROR violations) | `ViolationCollector` | `ValidatePlanDifferentialTest` | violations listed in declaration order; collector required |
| fingerprint | `fingerprint` | FAIL (registry said SKIP) | `FingerprintCollector` | `FingerprintPlanDifferentialTest`, `FingerprintPlanDeterminismTest` | feed order (proven below) |
| materialize | `materialize` | SKIP | target | `MaterializePlanDifferentialTest` | writes the resolved document to the target; the source is not modified |
| i18n | `i18n` | SKIP | target | `I18nPlanDifferentialTest` | none |
| vectorize | `vectorize` | SKIP (null vector, wrong dimension, provider exception) | target | `VectorizePlanDifferentialTest` (fake `HashingEmbeddingProvider`) | multi-valued fields: legacy throws out of the walk, PLAN records a skip |

Every differential test runs the demo documents and a generated corpus (60 jqwik tries, a seed per
document: generated strings, MLS envelopes including malformed entries, refs, nulls, vectors)
through legacy and PLAN and compares target JSON, edited source JSON, violations, digests or vectors.

## Tag selection

One rule, an explicit default per caller (`TagSelection`): objretrieval enrich/remove (and Fixup
through them) use `objretrievalDefault(tags)` (no tags: `basic` plus untagged; otherwise those tags
plus untagged); `ProjectionRunner` and registry callers that pass nothing use `TagSelection.ALL`
(same as `anyOfOrUntagged(empty)`, what a direct legacy mapper does); index/Lucene keep ignoring tags.
A group whose `getTags()` is null counts as untagged (no NPE). The cache key differs per selection.
`TagSelectionDefaultsTest` pins all of it.

## Error policy

`ProjectionResult` now carries kinds, `status()` (OK / PARTIAL / FAILED), `skipped()` and `errors()`.
FAIL throws `ProjectionFailedException` and records; SKIP records the field and continues;
FAIL_CLOSED is redact's. No `printStackTrace`, no NPE on null/absent values or null tags
(`ErrorPolicyTest`, which captures `System.err`). A walk-level `PropaccessError` fails runs that
contain a FAIL/FAIL_CLOSED kind and is recorded as a skip for SKIP-only runs (legacy objretrieval
returned null).

## Redact is fail-closed in every mode

Phase 1 (during the walk) records each selected path and computes its replacement on copies; phase 2
applies them. If anything fails, in any mode and at any field (compute error, unreadable path,
missing hmac key, a write that throws), every selected path is overwritten with `***`, the result is
FAILED, and `RedactionFailedException` is thrown. Legacy writes field by field, so a failure part way
leaves the earlier fields redacted and the later ones raw; `RedactPlanAtomicityTest` shows that
(10 mask fields and an hmac field with no key) next to PLAN's all-`***`. `RedactFailClosedTest`
forces a write failure on the Nth field for each of mask, hash, hmac, null and an unknown method,
for every N, plus the missing-key and unreadable-path cases. Test secrets are generated at run time.
One consequence: replacements are computed from the original values, where legacy hashed a parent
after its children had already been redacted.

## Fused walks

`runFused(List.of("enrich", "index"), ...)` and `("validate", "index")` compile one tree; each node
gets one composite action holding the kinds' actions in request order (so enrich runs before index at
a node whatever the group order), and the kinds share the walk's `ValueCache`: a path is read from
the document once, and a write through the editor invalidates it. A fused request takes one tag
selection (kinds with different defaults are rejected unless the caller passes one) and one walk
order. `FusedWalkEquivalenceTest` compares fused with two sequential walks over the demo documents
and 50 generated ones; `ValueCacheSharingTest` counts reads with a counting `JVS`.
Sequential equivalence is claimed for field-local edits only (an enrich whose result feeds another
field's index entry is not covered).

## Differences from legacy (all of them)

1. **No source mutation as a side effect of reads.** Without a `SourceEditor` the run works on a
   private snapshot (a copy that keeps the type), because reading a typed document stores computed
   dynamic values in it: legacy index on a `core_id` field adds `oid.id` to the caller's document
   (`NoSourceMutationOnReadTest` shows it, and that PLAN indexes the same value without changing the
   document). Enrich with an editor keeps the legacy behaviour on purpose: it is the one kind meant
   to leave computed values in the document.
2. **Outputs are copies** (index, i18n, materialize, vectorize, editor writes) (`OutputsAreCopiesTest`).
3. **Fingerprint order, proven first.** `FingerprintOrderProofTest` (written before any fingerprint
   code) shows legacy order is a `HashMap` function of the field-name set: not declaration order,
   shifting when an unrelated field is added, and following insertion order for hash-colliding names
   (`Aa`/`BB`). It is repeatable inside a JVM and across JVMs (`String.hashCode` is stable), so
   "nondeterministic" is the wrong word, but it is not an order a schema author controls. PLAN feeds
   in declaration order (`FingerprintPlanDeterminismTest`: identical across runs and a fresh JVM, changes
   when two fields are re-declared). Byte layout is legacy's: on a type declared in legacy's own order the
   digests are equal (`FingerprintPlanDifferentialTest`). **Stored fingerprints change when a caller
   switches to PLAN.** `WalkOrder.LEGACY` in the registration restores the old order if that is unacceptable.
4. **Materialize** writes the resolved document to the target; legacy replaced the reference in the
   source. An unresolvable reference writes nothing.
5. **Order of lists and keys** follows declaration order: violations, target keys. The tests compare
   violations as a multiset and JSON by equality.
6. **Error paths return recorded results** instead of logging (`Log.util.error`) and moving on:
   fingerprint is FAIL, index is FAIL for a malformed MLS entry (legacy logs and goes on), vectorize
   skips and records null vectors and wrong dimensions, validate turns unreadable paths into ERROR
   violations as before.
7. **A missing output is refused up front** (`IllegalArgumentException`): legacy silently did
   nothing when `violations`, `fingerprint`, `documentStore` or `embeddingProvider` was null.
8. **Redact** as described above.

Unchanged on purpose, and worth knowing: remove still selects groups named `enrich` (legacy's
selector; it removes anything with an enrich group), index/Lucene still ignore tags.

Environment issue seen on the way: enrich on a *typed* document with MLS content walks
`core_mlselem`'s dynamic NLP fields and recurses forever in `IsoLanguage.getPennAndTreebank` with the
fixture's language data, in legacy and PLAN alike (a `StackOverflowError`); the tests avoid that
combination.

## Benchmarks, HITORRO-72

`mvn test -Pbench` (`ProjectionBenchmark`, same hand-written harness; read the HITORRO-4 caveats
below). One small document with a field per kind, 20,000 timed iterations after 2,000 warm-up, each
iteration a fresh `JVS.read`. Three runs, µs per document, legacy / PLAN / legacy again:

| Kind | Run 1 | Run 2 | Run 3 |
|---|---|---|---|
| enrich | 1.24 / 1.56 / 1.29 | 1.40 / 1.55 / 1.26 | 1.33 / 1.62 / 1.29 |
| remove | 1.37 / 1.63 / 1.30 | 1.58 / 1.57 / 1.23 | 1.35 / 1.57 / 1.37 |
| validate | 1.00 / 1.24 / 0.95 | 1.00 / 1.26 / 0.98 | 1.10 / 1.30 / 1.02 |
| fingerprint | 1.40 / 1.87 / 1.42 | 1.37 / 1.69 / 1.35 | 1.39 / 1.77 / 1.40 |
| i18n | 1.04 / 1.23 / 1.03 | 1.04 / 1.37 / 0.99 | 1.03 / 1.33 / 1.00 |
| vectorize | 1.99 / 2.55 / 1.61 | 1.80 / 2.60 / 1.39 | 2.05 / 2.63 / 1.46 |
| materialize | 1.06 / 1.50 / 1.04 | 1.00 / 1.26 / 0.99 | 0.98 / 1.28 / 1.04 |
| redact | 1.00 / 1.69 / 0.94 | 0.99 / 1.52 / 1.04 | 1.03 / 1.73 / 1.01 |

Fused vs separate walks, µs per document, separate / fused / separate again:

| Pair | Run 1 | Run 2 | Run 3 |
|---|---|---|---|
| enrich + index | 4.32 / 3.13 / 3.08 | 4.15 / 2.83 / 2.94 | 4.20 / 2.83 / 2.70 |
| validate + index | 3.76 / 2.18 / 2.10 | 3.18 / 2.02 / 2.18 | 2.75 / 1.89 / 2.15 |

Reading them: **PLAN is slower per kind, by roughly 0.2 to 0.7 µs per document on a document that
costs about 1 µs to project** (consistently across runs; legacy-again is not slower than legacy, so
this is not warm-up). The cost is the snapshot copy that keeps reads from touching the caller's
document, the per-run context and result objects, and (redact, vectorize) the two-phase / copy work.
Enrich and remove with an editor skip the snapshot and are closest. A fused walk is about 25 to 35%
faster than the same two kinds run separately, because the snapshot, the context and the reads are
paid once. The index comparison from HITORRO-4 is unchanged. This is not JMH: treat differences of a
few tenths of a microsecond as noise, and expect real documents (larger, more fields) to shift the
balance towards the walk cost both engines share.

## Tests, HITORRO-72

- hitorro-jsontypesystem: 431 run, 0 failures, 9 skipped, with and without
  `-DargLine=-Dhitorro.projection.engine=PLAN`. New test classes (63 tests; the 8 differential
  classes also run a 60-try jqwik property each): `FingerprintOrderProofTest` (4), the eight
  `*PlanDifferentialTest`, `FingerprintPlanDeterminismTest` (4), `RedactFailClosedTest` (4),
  `RedactPlanAtomicityTest` (2), `ErrorPolicyTest` (8), `TagSelectionDefaultsTest` (6),
  `NoSourceMutationOnReadTest` (3), `OutputsAreCopiesTest` (6), `ProjectionRunnerTest` (4),
  `FusedWalkEquivalenceTest` (5), `ValueCacheSharingTest` (3), `ProjectionKindRegistryPlanTest` (6).
- hitorro-objretrieval: 61 run, 0 failures, with and without the flag. New: `JVS2JVSEnrichMapperPlanDifferentialTest`,
  `JVS2JVSRemoveMapperPlanDifferentialTest`, `FixupRetrieverPlanTest` (remove/add/enrichtags/removetags).
- hitorro-index: 107 run, 0 failures, with and without the flag (no change).
- **Coverage** (jacoco 0.8.12 run ad hoc; the pom has no coverage plugin) of
  `com.hitorro.jsontypesystem.projections.plan` and `.actions`: 606 of 670 lines (90%), 245 of 316
  branches (78%). Least covered: `MaterializePlanAction` (ids from numbers, odd shapes), `RedactPlanAction`
  (SHA-256-unavailable branches), `I18nPlanAction` (malformed-entry combinations), which the legacy
  differential exercises only partly.

## Release order and what is left for Chris

- Release hitorro-jsontypesystem first. The objretrieval branch uses `ProjectionRunner`, which is
  not in the published 4.1.0 its pom names, and per the ticket the dependency was not bumped. In the
  workspace I built jsontypesystem and put the jar over `4.1.0` in objretrieval's *local* `.mvn-repo`
  so its tests run; nothing was published to hitorro-maven. The objretrieval PR needs the version bump
  once jsontypesystem is released.
- **`PlaygroundController`** is in none of the three repositories here, so it was not moved. The call to
  make behind the flag (enrich shown; remove is the same with `"remove"`):
  `ProjectionRunner.run("enrich", type, jvs, PlanOutputs.create().editSource(jvs), TagSelection.objretrievalDefault(tags))`.
- Not done, as the ticket says: switching any caller's default to PLAN; index format changes (point
  fields, sortable doubles); NER fields in the default index; query-parser changes.
- Decisions for Chris: whether fingerprint stays in declaration order (stored fingerprints change) or
  uses `WalkOrder.LEGACY`; whether index should stay FAIL on a malformed MLS entry; whether remove
  should stop selecting groups named `enrich`; whether the snapshot cost is acceptable for index-heavy
  callers (a "trusted read-only" option would drop it).

---

# HITORRO-4: projection engine report (earlier work)

Three repositories, branch `sdlc/hitorro-4-projections-engine-compiled-type-direc` in each:
hitorro-jsontypesystem (#8), hitorro-index (#4) and hitorro-objretrieval (#6).

The work adds a second way to walk a type when building a projection plan (the PLAN engine,
switched on with `-Dhitorro.projection.engine=PLAN`), a single registry for projection kinds, and
a set of fixes that apply whether or not the flag is set. The PLAN engine still builds the same
`ExecutionBuilder` tree of per-field actions as before; it changes the order fields and groups are
visited in and, for the index kinds, how values are written. It does not generate code, and the
benchmarks below show no meaningful speed difference.

Everything in this report was built and run with JDK 21 and Maven 3.9 on an Apple M4 Max, against
an isolated local Maven repository (never `~/.m2`). Test counts are in "Tests".

## Versions and release order

| Repo | Version | Depends on |
|---|---|---|
| hitorro-jsontypesystem | 4.0.0 → **4.1.0** | hitorro-core 4.1.0 (published), basefile/streams 4.0.0 |
| hitorro-index | 4.0.0 → **4.1.0** | jsontypesystem 4.1.0, core 4.1.0, util 4.0.0 |
| hitorro-objretrieval | 4.0.0 → **4.1.0** | jsontypesystem 4.1.0, core 4.1.0, features/base 4.0.0 |

Minor versions, because the changes add API (the registry, the PLAN engine) and change some
behaviour without the flag (see below). hitorro-index and hitorro-objretrieval declare
hitorro-jsontypesystem and hitorro-core directly, through `hitorro-jsontypesystem.version` and
`hitorro-core.version` properties. Their other HiTorro dependencies (util, features, base 4.0.0)
still bring jsontypesystem 4.0.0 and core 4.0.0 transitively; Maven's nearest-declaration rule
picks the direct 4.1.0 declarations (`mvn dependency:tree` confirms it). No change to hitorro-util
was needed.

Release in layer order: merge and publish hitorro-jsontypesystem 4.1.0 to hitorro-maven first; the
index and objretrieval builds cannot resolve it until then.

## What changed

### hitorro-jsontypesystem

- **PLAN walk.** `Type.visitDeclarationOrder` / `Field.visitDeclarationOrder` follow each type's
  JSON `"fields"`/`"groups"` order instead of `HashMap` order. `BaseProjectionFactoryMapper.apply()`
  uses it only when the flag is set **and** the mapper opts in through `supportsPlanEngine()`.
  `IndexExecutionBuilderMapper` opts in; no other mapper in this repo does, so the flag cannot
  reorder redact, fingerprint or any other kind (`PlanEngineDeclarationOrderTest`).
- **Index kind under PLAN** writes through `IndexSink`/`JvsIndexSink` (`PlanIndexerAction`), which
  copies values instead of putting the source document's own nodes into the target.
- **`ProjectionKindRegistry`**: one place to register a kind (name, predicate, factory, error
  policy, optional PLAN factory). The nine existing kinds are pre-registered. `Type.projectionCache`
  looks a kind up in the registry the first time it is asked for, so a kind registered after `Type`
  has loaded (hitorro-index's "lucene") is found too. (An earlier version copied the registry in
  `Type`'s static initialiser and missed late registrations.)
- **`Type.getExecBuilderCache`** returns a cache shared per name, mapper class and predicate class.
  It used to build a new cache on every call, so callers that create a mapper per request rebuilt
  their plan every time. Keying by mapper class as well as name stops two callers that use the same
  name with different mappers from sharing one cache.
- `TagSelection`, `ErrorPolicy`, `ProjectionResult`: groundwork. The error policies are registered
  but not yet used by the action classes.

### hitorro-index

- `LuceneExecutionBuilderMapper` opts into PLAN; under the flag it builds `PlanLuceneIndexerAction`,
  which writes through `LuceneSink`, which calls the same `LuceneProjectionContext.addField` as the
  legacy action. It registers a "lucene" kind with `ProjectionKindRegistry`.
- `FieldPatternAnalyzerWrapper` memoises the analyzer per field name and shares one
  `NERMarkupLanguageAnalyzer` per language.
- Behaviour changes without the flag: see the next section.

### hitorro-objretrieval

- `BaseProjectionMapper.setCache()` passes its tag-qualified cache name to the mapper. Its
  per-request mappers now share one plan cache (asserted in
  `JVS2JVSRemoveMapperCharacterizationTest`).
- `JVS2SolrMapper` uses jsontypesystem's `IndexExecutionBuilderMapper`, so it follows the PLAN flag
  with no code change here. Note that despite its name it returns a projected `JVS`, not a
  `SolrInputDocument`; nothing in this repo builds Solr documents.

## Behaviour changes without PLAN

These apply whether or not `-Dhitorro.projection.engine=PLAN` is set:

- `RemoveExecutionBuilderMapper.me` was an `EnrichExecutionBuilderMapper`, so "remove" through that
  singleton (and through `Type.projectionCache.get("remove")`) read the field and left it alone. It
  now really removes (sets the field to null). objretrieval's `JVS2JVSRemoveMapper` builds its own
  `RemoveExecutionBuilderMapper` and was never affected.
- `IndexerAction` (jsontypesystem) and `LuceneIndexerAction` (index) throw `IllegalStateException`
  when building a plan if `solr_fields.json` / `lucene_fields.json` has no entry for a field's index
  method (or, for `IndexerAction`, did not load at all). They used to build the plan anyway and
  then NPE (`IndexerAction`) or silently skip the field (`LuceneIndexerAction`) on every document.
- `LuceneFieldTypes.loadConfiguration()` catches only `NullPointerException` (it caught
  `Throwable`), so a broken `lucene_fields.json` or an I/O error now propagates.
- `JVSLuceneSearcher.refresh()` closes the old reader and serves from the reader it just opened (it
  leaked both before). Callers that kept using the old searcher after `refresh()` will now get
  `AlreadyClosedException`.
- `JVSLuceneIndexWriter` no longer wraps every call in a `ReentrantReadWriteLock` (only the write
  lock was ever taken, around an `IndexWriter` that is already thread-safe). Facet configuration
  keeps a narrow lock of its own.
- `Type.getExecBuilderCache` shares one cache per name, mapper class and predicate class instead of
  creating a new one per call.
- `Type.projectionCache` resolves kinds through `ProjectionKindRegistry`, so all nine kinds (not
  just index/enrich/remove) and kinds registered later are available through it.

## Differences between legacy and PLAN

1. **Index kind: copies instead of shared nodes.** Legacy `IndexerAction` puts the source's own node
   into the target for object/array values, so changing the source after projection changes the
   target. PLAN copies. `IndexProjectionDifferentialTest.planDoesNotShareReferencesWithSource`
   projects, then changes the source, and checks the PLAN target is unchanged (and that the legacy
   target does change). Otherwise the two produce identical targets (`scalarFieldsMatch`, and a
   50-try jqwik property over generated documents).
2. **Fingerprint order.** Today's walk is `HashMap` order, which depends on the field names, not the
   order they are declared in: reordering fields in a type's JSON does not change the digest
   (`FingerprintOrderingTest`). Under PLAN the declared order drives the digest. No production
   fingerprint mapper opts into PLAN yet; when one does, stored fingerprints will change.
3. **Lucene: no difference.** Both engines call the same `LuceneProjectionContext.addField`;
   `LuceneIndexProjectionDifferentialTest` checks the documents are identical.
4. **All other kinds: unaffected by the flag in HITORRO-4**, because they did not opt in; HITORRO-72 moves them (top of this file).

## Benchmarks

`mvn test -Pbench` in hitorro-jsontypesystem runs `ProjectionBenchmark`. It is a hand-written
timing loop, not JMH: 2,000 warm-up and 20,000 timed iterations in one JVM, each projecting a fresh
`JVS.read` of a small two-field document, with no forking and no per-iteration statistics. Each
comparison is timed legacy, then PLAN, then legacy again, so warm-up and ordering effects show up
as a gap between the two legacy numbers. Three separate runs (µs per document):

| Measurement | Run 1 | Run 2 | Run 3 |
|---|---|---|---|
| fingerprint, legacy | 4.66 | 3.12 | 2.99 |
| fingerprint, PLAN | 4.02 | 2.45 | 2.32 |
| fingerprint, legacy again | 3.53 | 2.67 | 2.58 |
| index, legacy | 3.10 | 2.83 | 2.69 |
| index, PLAN | 3.72 | 2.34 | 2.27 |
| index, legacy again | 2.23 | 1.78 | 1.79 |
| enrich (baseline walk) | 1.22 | 1.30 | 1.25 |

Reading them:

- The second legacy measurement is always faster than the first (by 0.4–1.1 µs), so ordering
  explains most of the apparent PLAN gain in a legacy-then-PLAN comparison.
- Fingerprint: PLAN and the second legacy run are within 0.3–0.5 µs of each other, in both
  directions across runs. No meaningful difference.
- Index: PLAN is about 0.5 µs slower than the warmed legacy run in runs 2 and 3, which fits the
  copy it makes of each object value; run 1 is noisier.
- The earlier figures (fingerprint about 3.2–3.7 µs legacy vs 3.0 PLAN) came from a version of the
  benchmark whose "PLAN" fingerprint mapper did not opt into PLAN, so it timed the legacy walk twice;
  the gap was warm-up. The benchmark now uses an opted-in mapper.

Not measured: the Lucene writer stage (documents per second at 1 and 8 threads) and any
Lucene-specific legacy vs PLAN comparison in hitorro-index.

## Tests

### Configuration the tests need

Types load only from `$HT_BIN/config/types/*.json`, and the index kind's field types from
`$HT_BIN/config/jsonconfigs/solr_fields.json`; nothing is read from the classpath. In a hitorro-all
checkout jsontypesystem's surefire sets `HT_BIN` to the build root, which has `config/`. A
standalone checkout has none, and index/objretrieval do not set `HT_BIN` at all.

Each repo now has, under `src/test/.../testsupport`:

- `HtTestConfig`: `assumeCoreTypes()` / `assumeIndexConfig()` skip a test with a reason when the
  configuration is missing, instead of failing with "Field.getType() is null".
- `HtBinFallback`: runs once per test JVM before any test (a JUnit Platform
  `LauncherSessionListener` in jsontypesystem and index, a surefire JUnit 4 `RunListener` in
  objretrieval). If `$HT_BIN/config/types` has no `core_string.json`, it copies a fixture to a
  temporary directory and points `HT_BIN` at it: the `golden-config` test fixture in
  jsontypesystem (plus `iso639.psv` as `HT_DATA` when that is missing too), the core types shipped
  in the jsontypesystem jar in index, and those plus a `solr_fields.json` test resource in
  objretrieval. `-Dhitorro.test.noFixture=true` turns it off.
- `EngineFlag`: tests that switch `hitorro.projection.engine` save it first and restore it
  afterwards, so a run started with `-Dhitorro.projection.engine=PLAN` stays on PLAN.

### Results

"Fresh" is a new clone with no `config` and no `HT_BIN`; for jsontypesystem it sits next to a
hitorro-util clone, as in hitorro-all. "HT_BIN" is a hitorro-all checkout's configuration
(jsontypesystem: the module inside hitorro-all; index/objretrieval: `-DargLine=-DHT_BIN=<hitorro-all>`).

| Repo | Fresh | Fresh, no fixture | HT_BIN | HT_BIN + PLAN |
|---|---|---|---|---|
| jsontypesystem | 352 run, 1 failure, 9 skipped | 327 run, 1 failure, 31 skipped | 353 run, 2 errors, 9 skipped | 353 run, 2 errors, 9 skipped |
| index | 105 run, all pass | 105 run, 7 skipped | 105 run, all pass | 105 run, all pass |
| objretrieval | 45 run, all pass | 45 run, 7 skipped | 45 run, 1 failure | 45 run, 1 failure |

Failures that are not from this work and also happen on main:

- jsontypesystem, fresh: `TypeConfigIntegrityTest$Inherited.demoArticle`. The build's
  resource-copy step creates a partial `../config`, which the test then reads. main in the same
  layout: 300 run, the same 1 failure, 12 skipped.
- jsontypesystem, HT_BIN: the two `PAContextTypedTest` tests that need `Iso639Table`, which loads
  `$HT_DATA/iso639.psv`; `HT_DATA` defaults to `<build root>/data`, which the module does not have.
- objretrieval, HT_BIN: `Jackson2FormatGoldenTest.matchesJackson2Output` expects an NPE that only
  happens when the configuration is missing.

With the fixture turned off, the new tests skip; none error.

## Caveats

- **The flag can change while the JVM runs.** `ProjectionEngine.isPlanEngine()` reads the system
  property on every call, and the caches `Type.getExecBuilderCache` hands out keep the plans built
  under each engine apart (`Type.EngineAwareExecBuilderCache`), choosing on every `get`. So
  `System.setProperty("hitorro.projection.engine", "PLAN")` (or clearing it) switches the next
  projection, including for callers that hold on to their cache such as `JVSLuceneIndexWriter`.
  (Before 4.1.1 a cache served the plan built under whichever engine was active the first time it
  saw a type.) Switch between projections, not during one: a plan being built while the flag
  changes can be filed under the other engine. Mappers called directly (`mapper.apply(type)`, as
  the differential tests do) are not cached and always follow the flag.
- **`JVSLuceneIndexWriter` keeps its own "lucene" cache** built from `LuceneExecutionBuilderMapper.me`
  rather than going through the registry; with the cache now keyed by mapper class, that cache and
  the registry's "lucene" cache are separate, and both build equivalent plans.
- **`ErrorPolicy`/`ProjectionResult` are now wired in (HITORRO-72)** for the PLAN path (`PlanExecutorFactory`).
- **All nine kinds are on PLAN as of HITORRO-72**; see the section at the top.

## Out of scope (needs a decision)

- Whether NER `textmarkup` fields belong in the default Lucene index.
- Point fields for numbers and dates, and sortable doubles (index format change, needs a reindex).
- Changing `JVSQueryParser`/`LuceneSearchService` analyzer or language handling.
- Making PLAN the default for any caller.
- Lucene ignoring group tags (`LuceneExecutionBuilderMapper` uses only `indexFilter`); fixing it
  changes which fields are indexed.
