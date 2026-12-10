# Gradle Wrapper provenance and verification

The repository pins the Gradle Wrapper to **9.6.0**.

## Provenance

- Wrapper scripts and JAR are sourced from the official `gradle/gradle` repository tag `v9.6.0`.
- Official Wrapper JAR SHA-256: `497c8c2a7e5031f6aa847f88104aa80a93532ec32ee17bdb8d1d2f67a194a9c7`.
- Distribution: `https://services.gradle.org/distributions/gradle-9.6.0-bin.zip`.
- Official binary distribution SHA-256: `bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01`.
- The distribution checksum is pinned as `distributionSha256Sum` in `gradle/wrapper/gradle-wrapper.properties`.

## CI verification

The workflow uses `gradle/actions/setup-gradle@v4`, which validates the checked-in Wrapper JAR against Gradle's published checksums. CI runs all Gradle tasks through `./gradlew`, not a globally installed Gradle.

When upgrading Gradle:
1. Obtain the official Wrapper JAR and distribution checksums from https://gradle.org/release-checksums/.
2. Generate or update the Wrapper using a trusted Gradle distribution.
3. Update `distributionSha256Sum`.
4. Review the Wrapper JAR change as a security-sensitive binary change.
5. Confirm CI passes Wrapper validation and all build/test tasks.

Do not replace the Wrapper JAR with an arbitrary copy or omit distribution checksum verification.
