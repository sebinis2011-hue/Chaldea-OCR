# Roadmap

This roadmap is provisional. A stage is complete only when its acceptance criteria and tests pass.

## Stage 0 — Foundation

- [x] Create independent repository.
- [x] Record offline-first goals and initial architecture.
- [x] Define initial roadmap and contribution expectations.
- [x] Include GPL-3.0 license text in the repository.
- [x] Choose Android/Kotlin and Gradle baseline.
- [x] Add minimal Android library module and CI validation.
- [ ] Add a checked-in Gradle Wrapper and verify local contributor build.
- [ ] Resolve repository visibility and downstream library-license strategy.

**Exit criteria:** clean project structure and a reproducible baseline build.

## Stage 1 — OCR proof of concept

- [ ] Evaluate candidate local OCR engines and their Android integration.
- [ ] Verify licenses for engine, Android wrapper, native dependencies, and language data.
- [ ] Select Japanese and English language-data paths (`jpn`, `jpn_vert`, `eng` for the Tesseract candidate).
- [ ] Recognize a fixed set of sample images.
- [ ] Record accuracy, latency, memory, and APK-size baselines.

**Exit criteria:** a repeatable local OCR demo with documented limitations.

## Stage 2 — Stable library API

- [x] Define initial input, result, region, options, and engine types (provisional).
- [x] Define original-image coordinate contract.
- [x] Add initial model validation tests.
- [x] Define typed engine-independent errors and cooperative cancellation contract (adapter validation pending).
- [ ] Finalize Bitmap ownership and engine concurrency/lifecycle behavior.
- [x] Add affine coordinate transform utilities and regression tests.
- [x] Add initial Bitmap lifecycle/hardware instrumentation tests (CI result pending).
- [ ] Document a minimal consumer integration.

**Exit criteria:** a separate sample Android app can call the library without depending on engine-specific APIs.

## Stage 3 — Japanese and English game text

- [ ] Build a representative test corpus with permission-safe screenshots.
- [ ] Include Japanese horizontal/vertical and English horizontal fixtures.
- [ ] Measure small-font and dialogue recognition separately for JP and NA.
- [ ] Evaluate preprocessing options.
- [ ] Add configurable region grouping and text ordering.
- [ ] Track known recognition failures.

**Exit criteria:** documented results on the test corpus, not unsupported claims of perfect OCR.

## Stage 4 — Continuous frame processing

- [ ] Add cancellable, bounded frame scheduling.
- [ ] Avoid processing duplicate or unchanged frames unnecessarily.
- [ ] Stabilize region identities across frames.
- [ ] Measure battery, thermal behavior, and memory on real devices.

**Exit criteria:** stable continuous processing under documented device and workload conditions.

## Stage 5 — Public release

- [ ] Complete dependency and model notices.
- [ ] Publish API documentation and sample.
- [ ] Add release workflow and versioning.
- [ ] Publish known limitations and support policy.
- [ ] Invite external contributions after repository is public.

## Quality and bug-fix policy

Every stage includes bug fixing. Before marking a stage complete:

1. Reproduce each reported defect.
2. Add a regression test where practical.
3. Verify behavior on at least one physical Android device.
4. Re-run the full available test suite.
5. Record unresolved limitations.

Time estimates are not guarantees. Accuracy, device compatibility, and native build issues may change the schedule.
