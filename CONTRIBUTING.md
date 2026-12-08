# Contributing

Thank you for considering a contribution to Chaldea OCR.

The project is in an early architecture stage. Small, testable contributions are especially valuable.

## Before contributing

- Check existing issues and discussions to avoid duplicated work.
- For major architectural changes, open an issue describing the use case and trade-offs first.
- Do not add a dependency or model until its license and distribution terms have been checked.

## Pull requests

A good pull request should:

- Address one focused change.
- Explain the problem and the chosen solution.
- Include tests or reproducible manual test steps.
- Document performance or compatibility impact when relevant.
- Preserve offline operation of the core library.
- Update third-party notices when dependencies or model assets change.

## Bug reports

Include, when possible:

- Android version and device class.
- Library version or commit.
- Input image dimensions and format.
- Expected and actual output.
- Whether the issue is reproducible.
- Logs with personal data, tokens, and private content removed.

Do not upload copyrighted game assets or personal screenshots unless you have the right to share them. Small synthetic or permission-cleared test images are preferred.

## Code quality

- Keep engine-specific code behind adapters.
- Do not perform OCR on the Android main thread.
- Keep image coordinate transformations explicit.
- Avoid unbounded queues and caches.
- Add regression tests for fixed bugs.

## Licensing

By submitting a contribution, you agree that it may be distributed under the project's applicable license. Third-party code and assets must be clearly identified with their original license and attribution requirements.
