# HITORRO-4: projection engine report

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
4. **All other kinds: unaffected by the flag**, because they do not opt in.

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
- **`ErrorPolicy`/`ProjectionResult` are not wired into the action classes yet.**
- **Only the index kinds are proven under PLAN.** Redact, validate, fingerprint, materialize, i18n,
  vectorize, enrich and remove are registered but do not opt in.

## Out of scope (needs a decision)

- Whether NER `textmarkup` fields belong in the default Lucene index.
- Point fields for numbers and dates, and sortable doubles (index format change, needs a reindex).
- Changing `JVSQueryParser`/`LuceneSearchService` analyzer or language handling.
- Making PLAN the default for any caller.
- Lucene ignoring group tags (`LuceneExecutionBuilderMapper` uses only `indexFilter`); fixing it
  changes which fields are indexed.
