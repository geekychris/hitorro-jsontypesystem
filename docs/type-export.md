# Type export (descriptor, JSON Schema, Avro, protobuf)

HITORRO-73. Exports JVS types so other tools (Data Steward) can treat them as contracts. The code is the
`com.hitorro.jsontypesystem.export` package. Export only: nothing is imported back, and type config semantics
are unchanged.

```
type config ──► TypeDescriptor (versioned JSON) ──┬─► JSON Schema 2020-12
                                                  ├─► Avro .avsc
                                                  ├─► proto3 .proto
                                                  └─► DescriptorDiff (additive / breaking / projection-only)
```

Every format is rendered **from the descriptor**, never from the raw config, so they cannot disagree.

## CLI

The config directory is selected the usual way (`-DHT_BIN=<dir>` or the `HT_BIN` environment variable; types are
read from `$HT_BIN/config/types`). The class is in the library jar, so CI can run it with `java -cp`:

```
java -DHT_BIN=/path/to/hitorro-all -cp hitorro-jsontypesystem.jar:<dependencies> \
  com.hitorro.jsontypesystem.export.ExportCli export --format jsonschema --all --out build/types --revision "$GIT_SHA"

export --format {descriptor,jsonschema,avro,proto} (--type NAME ... | --all) --out DIR
       [--revision REV] [--bundle] [--include-computed] [--proto-numbers FILE] [--kinds a,b]
diff OLD NEW [--fail-on breaking|additive|any] [--json]        OLD/NEW: a descriptor file or a directory of them
```

| Format | File per type | Notes |
|---|---|---|
| `descriptor` | `<type>.descriptor.json` | |
| `jsonschema` | `<type>.schema.json` | `--type` also writes the schemas it `$ref`s, so references resolve. `--bundle` writes one `hitorro-types.schema.json` with `$defs`. |
| `avro` | `<type>.avsc` | Self-contained: referenced types are defined inline at first use. |
| `proto` | `<type>.proto` | Self-contained: referenced types are messages in the same file. |

Every run also writes `_manifest.json` (format, `sourceRevision`, and each file's sha256) and, only when there were
warnings, `_report.json`. Warnings are also printed to stderr. Names are the config file stem
(`demo_ticket`, `core_mls`); a type reference without an underscore resolves to `core_<name>`, as the type system does.

**Exit codes.** `export`: 0 success, 2 error (unknown type, bad arguments, unknown format). Nothing is written when
a type is unknown: all rendering happens before the first file is written, and files are moved into place
atomically. `diff`: 0 nothing at or above `--fail-on` (default `breaking`), 1 at least one change at or above it,
2 error.

Library: `TypeExporterApi.export(types, format, outDir, ExportOptions, ExportReport)`,
`TypeExporterApi.render(...)` (file name to content, no I/O), `TypeDescriptorBuilder.build(type, options)`,
`DescriptorDiff.compare(old, new)` / `compareAll(oldByName, newByName)`.

Output is deterministic: same config and options give byte-identical files. Maps are written in a fixed property
order, fields in declaration order (supertype fields first), files sorted, `\n` line ends, a trailing newline, no
timestamps and no absolute paths.

## Descriptor (v1)

```json
{
  "descriptorVersion": 1,
  "name": "demo_ticket",
  "description": "...",
  "super": "core_sysobject",
  "primitive": "string",          // only on primitive types such as core_string
  "fetchLang": false,
  "indexSeeker": "iso-language-seeker",
  "fields": [
    { "name": "tags", "type": "core_string", "primitive": "string", "vector": true, "i18n": false,
      "computed": false, "groups": [ { "name": "index", "method": "identifier", "tags": ["basic"], "isDefault": false } ] },
    { "name": "segmented", "type": "core_string", "primitive": "string", "vector": true, "i18n": true,
      "computed": true, "derivedFrom": ["segmented_span", "clean"], "mapper": "sentence-segmenter", "groups": [ ... ] }
  ],
  "projections": { "index": { "<field>": [ <the groups of that field the kind accepts> ] }, "enrich": { ... } },
  "configHash": "sha256:...", "contentHash": "sha256:...", "sourceRevision": "unspecified"
}
```

* `fields` is the effective list: inherited fields first, then the type's own, in declaration order. A field
  is **computed** when its config has a `dynamic` block (a disabled `dynamic_` key does not count). `derivedFrom`
  lists the `dynamic.fields` inputs with the leading `.` removed; `mapper` is the dynamic class, plus `:<inner mapper>`
  when `dynamic-mapper` names one.
* `type` is the referenced type; `primitive` is that type's primitive name, absent for composite types.
* `groups` are the field's `groups` entries. `projections` holds, per projection kind, the fields (and the groups
  of each) that the kind's own predicate from `ProjectionKindRegistry` accepts, which is the filter the projection
  engine applies. Kinds registered downstream (hitorro-index's `lucene`) appear when they are on the classpath; `--kinds`
  pins the set (or `ExportOptions.withKinds`).
* `contentHash` is the sha256 of the canonical (sorted-key, compact) descriptor without `contentHash`, `configHash` and
  `sourceRevision`: it changes only when the described shape changes. `configHash` fingerprints the raw config of the
  type and its supertype chain. `sourceRevision` is whatever `--revision` was given (a git sha in CI), default
  `unspecified`; the library cannot know it.
* Compatibility: `descriptorVersion` is 1. Any change to the descriptor, to a mapping table below, or to the
  `x-hitorro-*` extensions after release needs a version bump and an entry in the changelog at the end of this file.
  `TypeDescriptor.fromJson` rejects a version it does not know.

## Mapping tables

Primitive names are the config's `primitivetype` (a type with none is composite).

| Primitive | JSON Schema | Avro | Protobuf (proto3) |
|---|---|---|---|
| `string` | `string` | `string` | `string` |
| `url` | `string`, `format: uri` | `string` | `string` |
| `long` | `integer`, `format: int64` | `long` | `int64` |
| `int`, `short`, `byte` | `integer`, `format: int32` | `int` | `int32` |
| `double` | `number` | `double` | `double` |
| `float` | `number` | `float` | `float` |
| `boolean` | `boolean` | `boolean` | `bool` |
| `date` | `string`, `format: date-time` | `long`, `logicalType: timestamp-millis` | `google.protobuf.Timestamp` (imports `google/protobuf/timestamp.proto`) |
| anything else | `string` + warning | `string` + warning | `string` + warning |

A `date` is a string in JVS documents (the validator requires one), so JSON Schema uses an RFC 3339 string; Avro and
protobuf use their native instants.

| Concept | JSON Schema | Avro | Protobuf |
|---|---|---|---|
| Stored field | property, optional | `["null", T]`, `"default": null` | `optional T` (scalars), plain message field |
| Array (`vector`) | `{"type":"array","items":T}` | `["null", {"type":"array","items":T}]` | `repeated T` |
| Computed field | property with `readOnly: true` and `x-hitorro-derived` | omitted (`--include-computed` adds it with a `doc`) | omitted (`--include-computed` adds it) |
| Composite type | `$ref` to `<type>.schema.json` (`#/$defs/<type>` in a bundle) | record, defined inline at first use, then referenced by full name | message in the same file |
| i18n field | `x-hitorro-i18n: true` | no effect | no effect |
| Type with no definition | unconstrained property + `x-hitorro-unresolvedType` + warning | `string` + warning | `string` + warning |
| Primitive type as a file | the primitive's schema | the primitive's schema | a message with `value = 1` |
| Names | as in config | record `<type>`, namespace `com.hitorro.types` | message `PascalCase`, package `hitorro.types` |

Notes:

* **Nothing is `required`.** JVS types have no required-field concept, and documents are projected incrementally, so
  every property is optional, which is what Avro's nullable union and protobuf presence say as well. Schemas leave
  `additionalProperties` open.
* `x-hitorro-derived` is `{"inputs": ["segmented_span", "clean"], "mapper": "sentence-segmenter"}`.
  `x-hitorro-contentHash` on every schema is the descriptor's `contentHash`.
* Inheritance is flattened: a type's schema, record or message contains the inherited fields; there is no `allOf`.
* i18n text fields hold a plain string in the exported shape. The type validator also tolerates an object there;
  the schema does not.
* Dangling references exist in the golden-config fixture (the `dm_*` types name `core_text` and `core_identifier`,
  which have no config file). They are reported as warnings, not errors.

### Protobuf field numbers

Numbers are assigned in declaration order from 1 (skipping the reserved 19000-19999). That is deterministic but
**not wire-stable** across removals or reordering. For a stable numbering pass `--proto-numbers numbers.json`, a map of
type to field to number. Existing numbers are kept, a new field gets max+1, a removed field's number stays in the file
so it is never reused, and the file is rewritten after the run. Commit it next to the generated `.proto` files.

## Compatibility diff

`DescriptorDiff.compare(old, new)` returns sorted `DescriptorChange(kind, path, detail)` entries; `compareAll`
works on a set of types (a new type is ADDITIVE, a removed type BREAKING). `sourceRevision`, `configHash` and
`contentHash` are never reported.

| Class | Meaning | Changes |
|---|---|---|
| `BREAKING` | stored documents or readers can become invalid | field removed; field type changed (other than widening); `vector` flipped either way; stored to computed or computed to stored; `i18n` flipped; `super` changed; type `primitive` changed (other than widening); type removed |
| `ADDITIVE` | existing documents stay valid | field added; type added; numeric widening `byte→short→int→long`, `float→double` |
| `PROJECTION_ONLY` | indexing or enrichment behaviour changes, the document shape does not | group `method`, `tags` or `isDefault` changed (path `type.field.groups`); a field enters or leaves a kind's selection (`type.field.projections.<kind>`); `derivedFrom` or `mapper` changed; `indexSeeker`, `fetchLang` or `description` changed; a type reference changed while the primitive stayed the same |

Severity is `PROJECTION_ONLY` < `ADDITIVE` < `BREAKING`; `DescriptorDiff.highest(changes)` returns the worst. Because
the classification is by document shape, narrowing `long→int` is BREAKING and widening is ADDITIVE even though a
strict reader of the old shape may disagree; consumers that care can read `path` and `detail` themselves.

## Testing against another config

The tests run against the `golden-config` fixture (30 types) that `HtBinFallback` installs when `HT_BIN` has no types.
To run them against a hitorro-all checkout: `mvn test -DargLine=-DHT_BIN=/path/to/hitorro-all` (or export `HT_BIN`).

## Changelog

* 1: first release (HITORRO-73).
