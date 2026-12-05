# Stage 3 — structured entities and system inline Autofill

## Implementation

Structured entities use the existing Keystore-backed email/form stores, retaining their keys and existing values. Word prediction can be disabled independently of email/address suggestions. Form categories keep at most 24 values; normalized prefix lookup scans this bounded cache and returns up to three suggestions. No new plaintext database or account sync was added.

An input session retains the old editor connection and last valid candidate. Typed and pasted changes are detected without requiring a final Space or Enter. Only changed, recognized public fields are captured. Complete email fields include text after the cursor; generic messages capture the email token. Existing automatic email learning is retained. Address learning remains optional; the Save chip permits explicit saving without enabling automatic address learning. Private, OTP, no-learning, banking/password-manager and Incognito contexts use the shared protection policy and cannot capture or suggest local entities.

Address fields are recognized from postal inputType and English/German hints. Complete addresses retain line breaks. German `postcode city` lines also supply separate postcode/city values; the street line can supply a street field. Entire address storage is not limited to German formats. Phone and IBAN memory have separate opt-ins, disabled by default; IBANs require a format/checksum check, which is not account verification. Settings include a master entity toggle, system Autofill toggle, separate address/phone/IBAN controls, and clearing saved email/form values.

Tapping a saved entity replaces the whole recognized field, including the suffix after the cursor. In a generic message, an email suggestion replaces only the current email token. New-value Save chips include a value preview and report if storage/settings prevent saving.

On API 30+, the IME advertises inline support and requests up to three version-1 provider presentations. Provider-owned views are inflated once and retained across keyboard-view rebuilds and filtering within a field session. Field changes invalidate late callbacks. Ana does not inspect or store the content inside provider views. An unsupported renderer returns no inline request, allowing the system menu path; empty/failed views leave the local strip available. Provider availability and supported field types vary; no promise is made that every provider supplies saved addresses, phone numbers or OTPs.

## Validation

CI result and executed test totals are recorded in `progress.json`. Android tests exercise real EditText/InputConnection replacement and capture, Keystore persistence, private-field exclusions, and request metadata. Host lifecycle tests inject controlled provider-view callbacks to exercise asynchronous delivery, rebinding, one-time inflation and empty-response fallback.

The host tests do not establish end-to-end Google/Samsung/Bitwarden compatibility. Provider-specific checks and physical-device regression remain required in stage 6. API 28/29 service startup also remains in the final compatibility matrix. No intermediate APK is distributed or version/signing configuration changed.

## Reference APIs

- https://developer.android.com/identity/autofill/ime-autofill
- https://developer.android.com/reference/android/view/inputmethod/InlineSuggestion
- https://developer.android.com/jetpack/androidx/releases/autofill
