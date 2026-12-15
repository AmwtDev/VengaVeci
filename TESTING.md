# Automated testing

The repository currently contains Java services, a Python OpenAPI validator, and a
React/Node.js web application. Run each test tier from the repository root:

| Tier | Scope | Command |
| --- | --- | --- |
| Unit | Java domain/security/use-case tests and Python contract-validator tests | `mvn test`; `npm run test:python` |
| Functional/integration | Spring APIs with PostgreSQL and Keycloak Testcontainers; HTTP behavior of the Node.js BFF | `mvn verify`; `npm test --workspace apps/web` |
| Browser E2E | Guest storefront interactions and customer/owner demo flows, including the Keycloak PKCE redirect | `npm run test:e2e` |
| Load smoke | Low-volume HTTP load against the BFF anonymous-session endpoint | `npm run test:load` |

Java integration tests require Docker. Browser tests require Node.js and the
Playwright Chromium browser; install it with `npx playwright install chromium`.
The load smoke test starts its own local BFF and runs five connections for five
seconds. It is an executable baseline, not a production capacity claim. It does
not load-test the Java APIs or an AWS environment.

The Python tests require dependencies from
`automation/requirements-openapi.txt` and `automation/requirements-test.txt`.
CI emits Java JaCoCo XML, Java Surefire XML, and Python coverage XML for
SonarQube. The scanner does not run tests; execute the CI test steps first.
Configure the SonarQube project key, server URL, and token outside the
repository, then run `sonar-scanner` from the repository root. Do not commit
tokens or server credentials. JavaScript and React tests run in CI, but do not
currently publish JavaScript coverage to SonarQube.

React UI behavior is exercised through Playwright in a real Chromium browser.
The current UI includes demo-only storefront and owner actions; those tests do
not claim that the mock workflows persist to the backend.
