# Roadmap

This roadmap is provisional. Each stage is complete only when its acceptance criteria and tests pass.

## Stage 0 — Foundation

- [x] Create independent repository.
- [x] Record offline-first goals and initial architecture.
- [x] Define initial roadmap and contribution expectations.
- [ ] Confirm repository visibility and publish project license.
- [ ] Choose Android/Kotlin and Gradle baseline.
- [ ] Add minimal build and CI validation.

**Exit criteria:** clean project structure and a reproducible baseline build.

## Stage 1 — OCR proof of concept

- [ ] Evaluate candidate local OCR engines and their Android integration.
- [ ] Verify licenses for engine, Android wrapper, native dependencies, and language data.
- [ ] Select one Japanese language-data path.
- [ ] Recognize a fixed set of sample images.
- [ ] Record accuracy, latency, memory, and APK-size baselines.

**Exit criteria:** a repeatable local OCR demo with documented limitations.

## Stage 2 — Stable library API

- [ ] Define input, result, region, options, and error types.
- [ ] Return bounding boxes in original-image coordinates.
- [ ] Add cancellation and lifecycle handling.
- [ ] Add unit and instrumentation tests.
- [ ] Document a minimal consumer integration.

**Exit criteria:** a separate sample Android app can call the library without depending on engine-specific APIs.

## Stage 3 — Japanese game text

- [ ] Build a representative test corpus with permission-safe screenshots.
- [ ] Measure small-font and dialogue recognition.
- [ ] Evaluate preprocessing options.
- [ ] Add configurable region grouping and text ordering.
- [ ] Track known recognition failures.

**Exit criteria:** documented results on the test corpus, not unsupported claims of perfect OCR.

## Stage 4 — Continuous frame processing

- [ ] Add bounded frame scheduling.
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
