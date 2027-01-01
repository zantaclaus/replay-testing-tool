# mock-data

Generates the recorded runs of the playground. It loads the real `sample-handler-v1`, runs its handlers through their
replay adapters over generated orders with simulated services, records every run as production would, and writes the
export to the bucket and the same rows to the warehouse table `task_runs`. Everything is a function of the seed, the
hour, the peak and the rates.

```
scripts/load-mock-data.sh                                   # 3 days into the compose playground
scripts/load-mock-data.sh --from 2026120100 --to 2026120102 --peak 50000 --skip-warehouse
./gradlew -q :mock-data:run                                 # says what is missing, and lists every option
./gradlew -q :mock-data:run --args="<options>"              # the loader with options of your own
```

The loader replaces what the bucket and the warehouse hold of each hour it loads. It does not create the bucket.

## What an hour holds

- Hours 00 to 05: whole `allocate-order` runs only. A replay of v1 over them is all Match.
- Other hours also hold, each at its own rate (`--rate <kind>=<share>`):

| Kind | The run | A replay of `allocate-order` says |
|---|---|---|
| `release-order` | a whole run of the second handler | `out of scope`, `task type` |
| `foreign-task-type` | task type `refund-order`, which no handler owns | `out of scope`, `task type` |
| `unknown-state` | recorded state `CANCELLED` | `out of scope`, `state` |
| `null-column` | a null `input`, `calls` or `output` | `missing data`, the column |
| `malformed-input` | the input cut off half-way | `bad input`, `input` |
| `dropped-call` | one recorded call removed | `unrecorded call`, the call |

Every personal field and note starts with `CANARY-`. So does the member id inside every input and every
`quota.reserve` request, and a `deliveryNote` inside one input in ten.

## The planted file

`--planted <path>` writes what was planted and what each replay will report. The counts come from the triggers the
sample handler documents, evaluated on what v1 recorded; v2 is never run to make them.

The sample below is cut down to show the shape. A real file lists all six rates, every kind planted in the hour, all
six `expected` entries of the hour and every outcome of each, so its numbers add up where these do not.

```json
{
  "seed": 42,
  "peak": 2000,
  "rates": { "release-order": 0.02, "dropped-call": 0.003 },
  "hours": [
    {
      "hour": "2026120113",
      "runs": 1876,
      "planted": { "clean": 1814, "release-order": 35, "null-column:calls": 2, "dropped-call:quota.reserve": 1 },
      "changes": { "rename": 1642, "rounding": 204, "fraud": 79, "bug": 98 },
      "expected": [
        {
          "image": "v2",
          "handler": "allocate-order",
          "outcomes": [
            { "verdict": "match", "runs": 172 },
            { "verdict": "mismatch", "reason": { "kind": "difference", "detail": "state:/lines/*/total" }, "runs": 170 }
          ]
        }
      ]
    }
  ]
}
```

- `planted`: runs per kind; a null column and a dropped call are counted per column and per call.
- `changes`: clean `allocate-order` runs that trigger each change of v2. A run can trigger several.
- `expected`: one entry per image (`v1`, `v2`, `v2-approved`) and handler (`allocate-order`, `release-order`). Its
  `outcomes` are the groups of that replay's report for the hour, plus the Match runs: `verdict`, `reason.kind` and
  `reason.detail` are the report's own words, and the `runs` of an entry add up to the hour's `runs`.
