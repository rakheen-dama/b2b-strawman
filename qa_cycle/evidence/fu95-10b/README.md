# FU-95-10b — sanitise and audit unexpected MCP tool/resource errors

Backlog row 10b (`tasks/phase95-review-backlog.md`), MEDIUM, POPIA egress.

## Red (unfixed code, origin/main b79cbf100)

`./mvnw test -Dtest='McpUnexpectedToolErrorTest,McpResourceReadFailureTest'`: 7 run, 4 failed.
The failing tests are the four leak cases. The other three are pass-through and denial guards, and
they also pass on the unfixed code.

- `red-surefire.txt`: the Surefire summary. The two resource failures quote the JSON-RPC error the
  client received: `"Error invoking resource method: firmProfile in io.b2mash...FirmProfileResource.
  /nCause: duplicate key value ... Key (email)=(thandi.nkosi@example.co.za) already exists."`, with
  the same text in `data`.
- `red-tool-texts.txt`: the tool texts the client received over the real `/mcp` transport:
  - `list_matters {"status":"BOGUS"}` returned `Error invoking method: listMatters\n400 BAD_REQUEST,
    ProblemDetail[... detail='Invalid matter status: 'BOGUS'. Valid values: [...]']`
  - `get_matter {"id":"not-a-uuid"}` returned `Conversion from JSON to java.util.UUID failed\nCannot
    deserialize value of type `java.util.UUID` from String "not-a-uuid": ...`

## Green (fixed code)

- `green-targeted.txt`: 21/21 pass. The classes are `McpErrorTest` (3), `McpResourceReadFailureTest`
  (2), `McpUnexpectedToolErrorTest` (5) and `McpFrontDoorTest` (11).
- `inner-loop-mcp-architecture.txt`: all 40 `mcp/**` test classes plus `architecture/**`, 231 tests,
  0 failures.
- `verify-summary.txt`: the full `bash scripts/verify.sh` run on the code head (testcase counts from
  the Surefire and Failsafe XML).
