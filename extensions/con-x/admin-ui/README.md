# Admin UI

Browser-based admin UI for the Construct-X wallet. It runs inside the wallet process, in its own web context, and
calls the wallet services directly, without a round trip through the Identity or Issuer Admin API. Pages are
rendered on the server with Thymeleaf; htmx (bundled as a static file) makes navigation smoother. The UI texts are
German.

The module is on the classpath of both wallet launchers (`launcher/con-x-wallet`, `launcher/con-x-wallet-sql-vault`),
but the UI is **off by default**: without `conx.wallet.ui.enabled=true` it registers no port.

## Enabling and settings

| Setting | Default | Meaning |
| --- | --- | --- |
| `conx.wallet.ui.enabled` | `false` | Turns the UI on |
| `web.http.ui.port` | `15160` | Port of the UI |
| `web.http.ui.path` | `/ui` | Path of the UI |
| `conx.wallet.ui.session.timeout` | `1800` | Inactivity timeout of a login session, in seconds |
| `conx.wallet.ui.session.max-age` | `28800` | Maximum age of a login session since login, in seconds, however active it is |
| `conx.wallet.ui.session.cookie.name` | `con-x-admin-<hash>` | Session cookie name; the hash is built from the runtime id and the UI port, so several instances on one host (`localhost:8001`, `localhost:8002`) don't overwrite each other's session |
| `conx.wallet.ui.endpoint.credentials` | derived from `edc.hostname`, `web.http.credentials.*`; with `edc.iam.did.web.use.https=true` without port (ingress on 443 assumed), otherwise `http://<host>:<port>` | Pre-filled CredentialService URL for new participants; `{participantContextId}` is replaced on save |
| `conx.wallet.ui.endpoint.issuance` | derived from `edc.hostname`, `web.http.issuance.*` | Pre-filled IssuerService URL for new participants |
| `conx.wallet.ui.did.prefix` | `did:web:<edc.hostname>:`; without TLS plus `%3A<port>` if `web.http.did.port` is not 80 | Pre-filled start of the DID for new participants |

Set the last three whenever the wallet is reached under another host name than `edc.hostname` (reverse proxy,
Kubernetes service name).

Example for the local docker-compose setup of constructx-edc (`consumer-wallet`; the other wallets there use 10700
and 21700):

```yaml
ports:
  - "127.0.0.1:20700:15160"   # -> http://localhost:20700/ui, reachable from this host only
environment:
  - CONX_WALLET_UI_ENABLED=true
  - WEB_HTTP_UI_PORT=15160
  - WEB_HTTP_UI_PATH=/ui
```

For Kubernetes see [Deploying with Helm](#deploying-with-helm-recommendation).

Expose the UI port only internally or behind additional authentication, never on the same ingress as the DCP
endpoints.

## Features

### Dashboard

Totals, and warnings for:

- active participants without an active key,
- unpublished DIDs,
- held credentials that are expired or expire within 14 days,
- failed credential requests, and requests stuck for more than 10 minutes,
- failed issuance processes,
- credential definitions with a missing attestation or an unsupported format.

Below the warnings, the held credentials of all participants. DIDs and keys are shown per participant only.

### Participants (holder side)

- **Create** in two steps: first the `did:web` DID, then the participant with ID (derived from the DID as in the
  Bruno collection), key and service endpoints, all pre-filled. API key and STS client secret are shown once.
- **Manage**: activate, deactivate, delete, edit scopes.
- **Access data**: reveal (audited; never for super-users) or regenerate the API key and the STS client secret. A new
  STS secret takes effect at once.
- **DIDs**: publish, unpublish, add, replace and remove endpoints, view the document.
- **Keys**: add, activate, rotate, revoke.
- **Held credentials**: list, decoded detail, delete, [revocation check](#revocation-check-of-held-credentials).
- **Credential requests**: start and list; the list refreshes itself while a request is pending.

Pages with secrets don't stay in the browser history; reload and back show the access data tab without them.

### Issuer-Aktionen (issuer side)

There are no separate issuer objects: any participant can act as issuer, so this section starts with choosing the
participant.

- **Holders**: create (DID first), edit name and `properties`, delete. Holder ID and DID are fixed, because issued
  credentials are tracked by subject DID. The UI warns if the DID is already a holder at another participant of this
  wallet: EDC finds the holder of a credential request by DID only, not per issuer.
- **Delete or offboard holders**: a plain delete leaves issued credentials valid. Offboarding revokes all revocable
  credentials, then deletes the holder; see [Offboarding](#offboarding).
- **Attestations** of type `dev` and `holder`: create, edit (see [Editing attestations](#editing-attestations)),
  delete.
- **Credential definitions**: form or JSON editor in the API's shape. Validity must be greater than 0, since 0 would
  let every credential expire on issuance. The UI warns about missing attestations, several `dev` attestations,
  unsupported formats, a validity under one day and mappings that put no claim into the credential subject (see
  [EDC 0.18.2 limitations](#known-limitations-of-edc-0182)).
- **Issuance processes**, **issued credentials** with status list state and revocation, **status list credentials**.
  A revocation sets the bit in the status list at once; verifiers (connectors) notice it only when they load the
  status list again.

### Logs

The runtime's log output since its start: newest first, filter by level and text, stack traces, refreshed every
3 seconds while "live" is checked.

A monitor extension of this module (`LogBufferMonitorExtension`) keeps the last 2000 entries in memory, at most about
8 MB of text. EDC writes to all monitor extensions, so the console output (console-monitor) is unchanged; if no other
monitor extension is present, this one also writes to the console. Monitor extensions are created before the
configuration is read, so the buffer is filled whenever the module is on the classpath, also with
`conx.wallet.ui.enabled=false` (typically a few hundred KB). Each instance shows only its own log; the container log
stays the durable, central source.

### Hidden super-users

By default the participant lists (Participants, Issuer-Aktionen), the dashboard and the issuer-DID suggestions of the
request form leave out [super-users](#super-users) and everything they own. The checkbox "Super-User anzeigen" at the
bottom of the sidebar shows them; it applies to the current session and is off again after the next login. A
super-user's own page stays reachable by URL.

## Security

### Super-users

In this UI, a super-user is the configured `edc.ih.api.superuser.id`, the logged-in principal, or any participant
that holds both `identity-api:admin` and `issuer-admin-api:admin`. Only super-users can log in, and the UI does not
let anyone deactivate, delete or re-key them or change their scopes. For the same reason it never adds the two admin
scopes to a participant: that would create a super-user whose scopes the UI could not take back. Grant them via the
Identity API.

To replace a compromised super-user key, use the Identity API (`POST .../participants/<id>/token`) or write the new
key to the vault directly; `edc.ih.api.key.superuser` only takes effect on first start.

### Login and sessions

- Login with a super-user's API key (`edc.ih.api.key.superuser`, format `base64(id).secret`). The UI checks the key
  itself: the participant must exist, be `ACTIVATED` and hold both admin scopes, and the key is compared in constant
  time with the one in the vault. Keys of ordinary participants are rejected.
- The check is repeated on every request (reading the key from the vault each time), so deactivating the principal,
  removing a scope or regenerating its API key ends its sessions. The API key is never stored in the session or the
  cookie; the session keeps only its SHA-256 hash, to notice a key change.
- Sessions live in memory, so they are lost on restart. They end after `conx.wallet.ui.session.timeout` without
  activity, and at the latest `conx.wallet.ui.session.max-age` after login. Polling requests (`poll=1`, used by the
  log page and the request list) don't count as activity, so an open page does not prevent the inactivity logout.
- The cookie is `HttpOnly`, `SameSite=Strict`, and `Secure` under HTTPS, also behind a proxy that sets
  `X-Forwarded-Proto`.
- Failed logins are slowed down per source address: 3 free attempts, then 1 s, 2 s, 4 s ... up to 5 min. Only one
  login attempt per source runs at a time; parallel ones get 429 at once, so a burst of requests can't get around the
  delay. The source is the TCP peer address; `X-Forwarded-For` is not trusted because it can be forged.

### Requests and pages

- Every POST needs the session's CSRF token (form field `_csrf` or header `X-CSRF-Token`). SameSite does not separate
  instances on different localhost ports, so the token is the actual CSRF protection.
- Content-Security-Policy without inline scripts or styles, `frame-ancestors 'none'`, `Cache-Control: no-store` on all
  pages. htmx runs with `allowEval=false` and without history cache, so pages with secrets don't end up in
  `localStorage`.
- Because the UI bypasses the API authorization, its facades check that every resource belongs to the participant it
  is addressed under. Some services don't check this themselves (e.g. `revokeCredential(id)`,
  `deleteAttestation(id)`).
- Login, failed login, logout and every write action are written to the monitor as `AUDIT ...` lines, as are reveals
  of secrets and revocation checks. Keys, secrets and session ids are never logged.

### Behind a reverse proxy or with several replicas

- All users share the proxy's login throttle counter, so failed attempts of one slow down everyone.
- The cookie gets `Secure` only if the proxy sends `X-Forwarded-Proto: https` (ingress-nginx does by default).
- Sessions are per instance: with several replicas you need sticky sessions. The log page shows only the instance
  that serves the request.

## Design notes

### Editing attestations

The API has no update for attestation definitions. The UI edits by deleting the attestation and creating it again
with the same id, in one transaction. The new version is validated first; if anything fails inside the transaction
the UI throws, so the delete is rolled back (`createAttestation` only returns a failed result, which alone would let
the delete commit). The in-memory store has no rollback; there only the up-front validation protects.

Deleting an attestation that credential definitions still reference is allowed on purpose (e.g. to change a `dev`
attestation's configuration at runtime); the UI only warns. A changed attestation only affects credentials issued
afterwards.

### Offboarding

Offboarding is not one transaction. It stops at the first failing revocation, before the holder is deleted;
credentials revoked up to then stay revoked.

Issued credentials are found by their subject DID. As a cross-check the UI counts the holder's `DELIVERED` issuance
processes, which are stored by holder ID. If there are such processes but no credential under the DID, offboarding
changes nothing and says so. Afterwards it reports credentials without status list entry (they stay valid until they
expire) and fewer credentials than delivered processes.

### Revocation check of held credentials

A "Prüfen" button in the credential tables and on the credential page asks the issuer whether it has revoked or
suspended the credential. It downloads the status list credential named in the credential's status entry and reads
the credential's bit, using EDC's own revocation list services (`BitstringStatusListEntry`, `StatusList2021Entry`,
signature check for JWT status lists, accepted content types from `edc.iam.credential.revocation.mimetype`), but with
new instances per click, so the answer never comes from a cache. Each check makes an outgoing HTTP request to the URL
in the credential, the same request EDC's credential watchdog makes.

The result is only shown; the credential store is not changed. The watchdog already checks every minute
(`edc.iam.credential.status.check.period`) and sets `REVOKED` or `SUSPENDED` itself, but it reads status lists through
a cache (`edc.iam.credential.revocation.cache.validity`, default 15 minutes), so a fresh revocation can show up there
that much later.

## Known limitations of EDC 0.18.2

Most of these were found by reading EDC's code or bytecode. Check them again after an EDC update.

- **Status list content type.** EDC parses a downloaded status list as plain JSON only if
  `edc.iam.credential.revocation.mimetype` is exactly `application/json`; it decides by this setting, not by the
  response's `Content-Type`. Any other value (default `*/*`, also a list like `application/json,application/vc+jwt`)
  makes it treat the response as a JWT and validate its signature. Construct-X issuers serve unsigned JSON status
  lists. The connectors set `application/json`, and so do the wallets of the local compose setup in constructx-edc,
  but the Helm wallet charts don't. In a wallet with the default, the UI's revocation check fails with "Validation of
  status list credential JWT failed" (the UI then names the setting), and according to the code the watchdog fails
  the same way and moves such credentials to `ERROR` (not observed at runtime). The flip side: with the setting,
  signed (JWT) status lists can't be read, so it has to change if issuers start signing them.
- **Only two credential formats.** EDC registers credential generators and DCP profiles only for `VC1_0_JWT` and
  `VC2_0_JOSE` (`IssuanceServicesExtension`). The UI offers only these (`IssuerFacade.SUPPORTED_FORMATS`) and refuses
  to save definitions with another format; the registry cannot list its formats. In a DCP credential request the
  holder sends only the credential definition ID: the format and type the holder enters are local bookkeeping, the
  issuer's credential definition decides.
- **`VC2_0_JOSE` without holder DID.** `JoseVcdm20CredentialGenerator` writes the holder DID neither into
  `credentialSubject.id` (it serializes only the subject's claims) nor as `sub`; `VC1_0_JWT` sets `sub`. The holder
  wallet (`JwtToVerifiableCredentialTransformer`) needs one of them and fails with a `NullPointerException`
  ("defaultObj"), so delivery fails and the issuer logs "failed to Deliver Credentials" with an empty cause. `dev`
  attestations put the DID into `content.id` themselves; for `holder` attestations it has to come from the holder's
  properties. The UI therefore pre-fills new holders with the property `id` = DID, and new credential definitions
  with the optional mappings `id` → `credentialSubject.id` and `content` → `credentialSubject`.
- **Subject without claims.** The holder wallet refuses a credential whose subject has no claim besides `id`
  (`CredentialSubject` builder: "CredentialSubject must contain claims"), in both formats. The UI warns if no mapping
  writes to `credentialSubject` other than `credentialSubject.id`; whether the mappings yield values depends on the
  attestations at issuance time, which the UI cannot know.
- **Failed delivery is not reported to the holder.** A credential request whose delivery failed stays `REQUESTED`;
  the request list shows a hint once it stops refreshing.
- **Suspend/resume** of credentials is not implemented (service throws, API answers 501).
- **Credential offers** (DCP `CredentialOfferMessage`, issuer-initiated issuance) are broken, so the UI leaves them
  out. The issuer side works (`IssuerCredentialOfferService`, Issuer Admin API `POST .../credentials/offer`; the
  credential object id is the credential definition id), and the holder-side modules (`credential-offer-api`,
  `credential-offer-handler`) are active in the con-x launchers. But the holder's `CredentialOfferApiController` drops
  the credential object `id` when storing the offer. The `CredentialOfferHandler` then starts a credential request
  without a credential definition id, which the issuer cannot match to a definition, so no credential is issued,
  yet the offer is marked `PROCESSED`. Not reproduced at runtime. Patching the wallet fork would not help, because the
  launchers use the upstream jars. Also, the holder cannot reject offers (`REJECTED` is never set), and no API lists
  received offers.

## Not covered

- Suspend/resume and credential offers (see above).
- The `database` attestation type (left out for now).
- DCP simulation, external checks (`did:web` resolution, endpoint reachability), rule preview, export/import,
  configuration view.
- Built-in Helm support (see the recommendation below) and login via OIDC.

## Deploying with Helm (recommendation)

The Helm charts (`helm/wallet`, `helm/issuer-wallet` in the script-collection repository) don't configure the UI yet.
Both derive container ports, service ports and ingress paths from the map `wallet.endpoints`, and pass `wallet.env` to
the container, so the UI can already be enabled with values alone:

```yaml
wallet:
  image:
    tag: "<an image built with the admin-ui module>"   # wallet:0.18.0-2 does not contain it
  endpoints:
    ui:
      port: 15160
      path: /ui
  env:
    CONX_WALLET_UI_ENABLED: "true"
    WEB_HTTP_UI_PORT: "15160"
    WEB_HTTP_UI_PATH: "/ui"
    # the charts set EDC_HOSTNAME to the in-cluster service name, so set the public values explicitly:
    CONX_WALLET_UI_DID_PREFIX: "did:web:<public hostname>:"
    CONX_WALLET_UI_ENDPOINT_CREDENTIALS: "https://<public hostname>/api/credentials/v1/participants/{participantContextId}"
    # issuer-wallet only (the wallet chart has no issuance endpoint):
    CONX_WALLET_UI_ENDPOINT_ISSUANCE: "https://<public hostname>/api/issuance/v1beta/participants/{participantContextId}"
    # read the unsigned con-x status lists as JSON (see "Known limitations"):
    EDC_IAM_CREDENTIAL_REVOCATION_MIMETYPE: "application/json"
```

Then reach it only from the operator's machine:

```shell
kubectl port-forward svc/<wallet service> 15160:15160   # -> http://localhost:15160/ui
```

Without the `CONX_WALLET_UI_*` URL settings, the form for new participants would pre-fill DIDs and service endpoints
with the in-cluster service name (`did:web:<chart fullname>:`). In the wallet chart, empty the pre-filled
IssuerService field when creating a participant (an empty field adds no IssuerService endpoint). The sidebar and the
page title show `edc.hostname`, i.e. the service name.

Recommendations for the charts themselves, once the UI is wanted there:

- Add `ui` to `wallet.endpoints` and set `WEB_HTTP_UI_PORT`/`PATH` in the runtime ConfigMap like the other endpoints,
  plus a switch `wallet.ui.enabled` (default `false`) that sets `CONX_WALLET_UI_ENABLED`. While it is off, the runtime
  opens no UI port, so render the `ui` container and service port only when the switch is on.
- Derive `CONX_WALLET_UI_DID_PREFIX` and `CONX_WALLET_UI_ENDPOINT_*` from `wallet.publicHostname` and
  `wallet.didweb.https`, the way the charts already build other public URLs (in the wallet chart without an
  IssuerService URL).
- Never add `ui` to the public ingress (credentials, did, sts). Document port-forward as the default access. If an
  ingress is needed, use a separate internal one like the existing ingress for the admin APIs (wallet: `identity`;
  issuer-wallet: `issueradmin`, `identity`), with TLS and ideally an IP allowlist or additional authentication at the
  ingress. See [Behind a reverse proxy](#behind-a-reverse-proxy-or-with-several-replicas).
- Keep `replicaCount: 1` and autoscaling off for wallets with the UI enabled, or configure sticky sessions.
- Login uses the super-user key (`wallet.superuser.apiKey` or the externally provided superuser secret); no extra
  secret is needed.
- Set `EDC_IAM_CREDENTIAL_REVOCATION_MIMETYPE=application/json` in the runtime ConfigMap of both charts, independent
  of the UI switch, as the constructx-connector chart already does for the connectors (see
  [Known limitations](#known-limitations-of-edc-0182)).

## Third-party content

- `src/main/resources/adminui/static/construct-x-logo.jpg`: the Construct-X logo, taken from the Construct-X Policy
  Hub (`frontend/src/assets/images/CX-BWM-quer-RGB.jpg`), where non-code files are licensed under CC-BY-4.0.
- `src/main/resources/adminui/static/htmx.min.js`: htmx 2.0.11 (BSD Zero Clause License), bundled unchanged.
- Java dependencies added by this module: Thymeleaf 3.1.7 (Apache-2.0) with its transitive dependencies attoparser,
  unbescape (both Apache-2.0), OGNL (Apache-2.0) and javassist (MPL-1.1/LGPL-2.1/Apache-2.0). `dockerize` lists them
  in the image's `/DEPENDENCIES` automatically.

### License check

Eclipse Dash 1.1.0 (2026-12-09, runtime classpath of `launcher/con-x-wallet`; result in the repository's
`DEPENDENCIES`) approves all of the above except OGNL 3.4.17, which is `restricted` only for lack of license data.
Con-x is not an Eclipse project, so no Dash review is needed: OGNL is Apache-2.0 without NOTICE file, and the image
ships the license text (`/app/LICENSE`) and the artifact list (`/app/DEPENDENCIES`). The only other restricted entry
is Fraunhofer's own `super-user-seed-extension`.

To repeat the check (`dash.jar` = `org.eclipse.dash.licenses` from `repo.eclipse.org`, repository `dash-licenses`):

```shell
./gradlew :launcher:con-x-wallet:generateRuntimeClasspathDeps
grep -E '^[^:]+:[^:]+:[^:]+$' launcher/con-x-wallet/build/docker/runtimeClasspath-dependencies.txt \
  | awk -F: '{print "maven/mavencentral/"$1"/"$2"/"$3}' | sort -u > /tmp/deps.txt
java -jar dash.jar -summary DEPENDENCIES /tmp/deps.txt
```
