## 1. Tests

- [x] 1.1 Add the `distributionTest` task and `ShadowJarTest` with `@SVCs({"atunko:SVC_CLI_0006.2"})`; confirm that it fails on the current JAR
- [x] 1.2 Add `ShadowJarWebUiTest` with `@SVCs({"atunko:SVC_CLI_0006.3"})`

## 2. Implementation

- [x] 2.1 Merge service registrations, YAML files and type tables in `shadowJar`
- [x] 2.2 Run the task as part of `check`
- [x] 2.3 Build the frontend for production and align the Vaadin versions

## 3. Verification

- [x] 3.1 Compare `list` of the shadow JAR with the libraries, and run `UpdateGradleWrapper` with the shadow JAR
- [x] 3.2 Run the affected tests and validate OpenSpec
