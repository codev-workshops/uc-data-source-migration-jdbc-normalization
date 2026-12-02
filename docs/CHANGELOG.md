# Change Log

A plain-language record of every change made on `rakhitha/main`: what changed and why.
Small fixes are described here in full. Larger modernisation work is summarised here and
links to its story or design document for the details.

Newest entries first.

---

## 2026-12-02 — Fix the broken build and README (`feature/rakhitha/fix-build`)

**What changed**

1. `pom.xml`: replaced the invalid `<relativeTo/>` tag in the `<parent>` block with `<relativePath/>`.
2. Added the Maven wrapper scripts `mvnw` and `mvnw.cmd`, and regenerated
   `.mvn/wrapper/maven-wrapper.properties` with `mvn wrapper:wrapper`. Maven stays at 3.9.6.
   Added `.gitattributes` so `mvnw` is always checked out with LF line endings and
   `mvnw.cmd` with CRLF.
3. `README.md`: corrected the payment history endpoint from `GET /api/payments/loan/{loanId}`
   to `GET /api/loans/{loanId}/payments`.
4. Added this change log, `docs/CHANGELOG.md`.

**Why**

1. `relativeTo` is not a Maven POM element, so Maven rejected the file
   ("Malformed POM ... Unrecognised tag: 'relativeTo'") and nothing could be built or run.
   `<relativePath/>` is the intended tag: it tells Maven to fetch the Spring Boot parent
   from the repository instead of looking for `../pom.xml`.
2. The README's Quick Start says to run `./mvnw spring-boot:run`, but only the wrapper
   properties file was committed, not the scripts, so that command failed. With the scripts,
   the project builds without a local Maven install. Without `.gitattributes`, a Windows
   checkout with `core.autocrlf=true` gives `mvnw` CRLF line endings, and running it from
   WSL or Git Bash fails before Maven starts.
3. The README listed an endpoint that does not exist. `LoanController` serves payment history
   at `/api/loans/{loanId}/payments`.
4. To keep one plain-language record of every change and the reason for it, in `docs/`
   next to the other project documents.

**Impact**

No change to application behaviour. The project now builds, and `./mvnw test` passes
(1 test: application context loads).
