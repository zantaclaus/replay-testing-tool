# Replay Tool: documents

Every document, what it answers and who it is for. Start with [overview.md](overview.md) when the tool is new to you.

| Document | Answers | For |
|---|---|---|
| [../README.md](../README.md) | How do I get from a clone to a finished replay? Which commands are there, and what is in each folder? | anyone on the first day |
| [overview.md](overview.md) | What problem does the tool solve, what are its parts, and how does one replay go from the form to the report? | a new engineer, an AI agent |
| [glossary.md](glossary.md) | What does this word mean, where is it defined in the code, and how is it spelled in the API? | everyone, as a look-up |
| [requirement.md](requirement.md) | What must the tool do? | whoever judges whether a behaviour is right |
| [architecture.md](architecture.md) | How is it built, and why this way? Processes, modules, queue, protocol, coverage, images, data safety. What does an hour's failure mean, and what does the tool leave to its deployment? | an engineer or agent who changes the design, an operator |
| [adapter.md](adapter.md) | How is a handler connected to the tool? The Scala kit, the handler contract, and the steps to add a handler | an adapter author |
| [api.md](api.md) | Which endpoints are there, which body does each take and give, which fields come later, and which error words exist? | a caller of the API, a page author |
| [settings.md](settings.md) | Which environment variables are there, with which defaults and limits, and how much memory does an instance need? | an operator |
| [measurements.md](measurements.md) | How fast is it, how much memory does it use, what was not done or done differently, and where do the pages differ from the mock-ups in `design/`? | an operator, a reviewer |
| [conventions.md](conventions.md) | How is code written and tested here, and when is a change done? | an engineer or agent about to change code |

Outside `docs/`: [../mock-data/README.md](../mock-data/README.md) describes the generated hours and the file the
end-to-end tests assert against, [../kit-consumers/README.md](../kit-consumers/README.md) describes the two builds
that take the kit as published jars, and `contract/` holds one JSON sample per API body.

## Reading orders

**A new engineer**

1. [overview.md](overview.md): the whole system in ten minutes.
2. [../README.md](../README.md): run `make demo` and watch one replay.
3. [architecture.md](architecture.md): "Processes" and "Modules", then the section of the part you will work on.
4. [conventions.md](conventions.md): before the first change.
5. [glossary.md](glossary.md): whenever a word is unclear.

**An adapter author**

1. [overview.md](overview.md): "One run in a lane" and "Verdict, reason, rule, coverage".
2. [adapter.md](adapter.md): "Before you start", then steps 1 to 5.
3. `kit-consumers/sbt` or `kit-consumers/gradle`: a complete build to copy. `sample-handler-v2/` is a larger adapter,
   with rules.
4. [glossary.md](glossary.md): Rule, Path, Difference, Coverage scope.

**An operator**

1. [overview.md](overview.md): "The parts" and "From the form to the report".
2. [settings.md](settings.md): every variable, and "The memory of an instance".
3. [architecture.md](architecture.md): "Queue, leases, finalize" with "When an hour or a replay does not move",
   "Images", and "Data safety" with "What the tool leaves to its deployment".
4. [measurements.md](measurements.md): what to expect of lanes, memory and time.
5. [api.md](api.md): the health endpoints and `GET /service/readiness`.

**An AI agent about to change code**

1. `AGENTS.md` at the root: the modules, the commands and the hard rules (`CLAUDE.md` imports it).
2. [conventions.md](conventions.md): "Where a change goes" and the section of the language you will write.
3. [glossary.md](glossary.md): use the words and the fixed spellings exactly.
4. [architecture.md](architecture.md): the section of the part you change.
5. [api.md](api.md) and `contract/`: only when an API body changes.
