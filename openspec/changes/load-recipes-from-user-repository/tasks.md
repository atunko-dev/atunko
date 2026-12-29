## 1. reqstool traceability

- [ ] 1.1 Add CORE_0027, .1, .2, .3 (draft text in design.md) to `docs/reqstool/requirements.yml`
- [ ] 1.2 Add SVC_CORE_0027, .1, .2, .3 to `docs/reqstool/software_verification_cases.yml`

## 2. Load modules (TDD, against a `file://` Maven repository fixture, no network)

- [ ] 2.1 Test resolving a module with a transitive dependency and credentials from `settings.xml`; `@SVCs({"atunko:SVC_CORE_0027.1"})`
- [ ] 2.2 Implement config reading and the resolver; `@Requirements({"atunko:CORE_0027.1"})`
- [ ] 2.3 `EnvironmentProvider` loads resolved modules, classified `USER`
- [ ] 2.4 Tests for unresolvable module and malformed file, then warnings; `@SVCs`/`@Requirements` CORE_0027.2
- [ ] 2.5 Missing-recipe error and the `list`/`search` hint name `recipe-modules.yml`

## 3. Daemon

- [ ] 3.1 Test, then fingerprint check and daemon replacement; `@SVCs`/`@Requirements` CORE_0027.3

## 4. Stop bundling

- [ ] 4.1 Remove the MSAL dependencies; declare the Apache modules directly
- [ ] 4.2 Add the licence guard to `check`; test it; `@SVCs`/`@Requirements` CORE_0027
- [ ] 4.3 Fix tests that relied on MSAL recipes

## 5. Docs and verification

- [ ] 5.1 Antora `cli.adoc` and README, with the ready-made `recipe-modules.yml`
- [ ] 5.2 `./gradlew spotlessApply build`, `openspec validate --all --strict`
- [ ] 5.3 Manual check: configure `rewrite-spring` from Maven Central, list and run one recipe
