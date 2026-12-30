# Tasks

## 1. Round-trip

- [x] 1.1 Write `LstCodecTest` with a multi-file, multi-format fixture; annotate `@SVCs` SVC_CORE_0026
- [x] 1.2 Add fidelity tests (printed text, types, type-based recipe results); annotate `@SVCs` SVC_CORE_0026.1
- [x] 1.3 Implement `LstCodec` in `io.github.atunkodev.core.lst`; annotate `@Requirements` CORE_0026, CORE_0026.1

## 2. Measurement

- [x] 2.1 Write `LstMeasurementTest`; annotate `@SVCs` SVC_CORE_0026.2
- [x] 2.2 Implement `LstMeasurement` and the `measureLst` task; annotate `@Requirements` CORE_0026.2
- [x] 2.3 Run it on `atunko-core` for each encoding and layout

## 3. Record

- [x] 3.1 Write `docs/design/lst-disk-serialization-spike.md` with the numbers and go/no-go
- [x] 3.2 `./gradlew spotlessApply build`, `openspec validate --all --strict`
