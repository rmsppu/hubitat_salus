# Salus Hubitat Integration - Status Report

## Project Overview
- **Repository**: https://github.com/rmsppu/hubitat_salus
- **Target Platform**: Hubitat Elevation (Groovy)
- **Device Target**: Salus UG800/UGE600 Gateway with iT600 devices
- **Current Status**: EUID decryption failing on Hubitat despite working local2gateway CLI

---

## Issues Encountered

### 1. Missing Closing Brace (Fixed - Commit 9416e9d)
- **Symptom**: Hubitat compilation error "Method definition not expected here at line 867"
- **Root Cause**: `testEuidCommunication()` method missing closing `}`
- **Resolution**: Added missing brace before `euidTestResponseHandler()`

### 2. JSON Lexing Error on Binary Response (Fixed - Multiple Commits)
- **Symptom**: `groovy.json.JsonException: Lexing failed on line: 1, column: 1, while reading '�'`
- **Root Cause**: Hubitat's `httpPost` auto-parses response as UTF-8 JSON when gateway returns `Content-Type: application/json`, even with `textParser: false`
- **Resolution Path**:
  1. Added `textParser: false` to httpPost params (partial)
  2. Added `requestContentType: "application/json"` (no effect)
  3. Changed `contentType: "text/css"` while keeping `Content-Type: application/json` header (WORKED - prevents Hubitat JSON parsing)
  4. Reverted to `text/css` after regression (Commit d0bba30)

### 3. InputStream vs byte[] Response Handling (Fixed - Commits 90ee543, c099e32, 73a168c)
- **Symptom**: `No such property: length for class: java.io.ByteArrayInputStream`
- **Root Cause**: With `textParser: false`, Hubitat returns response as `ByteArrayInputStream` instead of `byte[]`
- **Resolution**: Added type checking and manual `ByteArrayOutputStream` copy loop to convert InputStream to byte[]

### 4. EUID Decryption Failure - "Given final block not properly padded" (CURRENT BLOCKER)
- **Symptom**: Both AES-256-CBC and AES-128-CBC decryption fail with padding error
- **Response Data**: 12,368 bytes, first 32 bytes: `85 38 69 7a 85 16 d9 71 0e 21 5d 73 30 5e 05 46 c2 5f dd 2d 1f 62 59 5c 96 07 ac f5 d3 29 0b ba`
- **EUID**: `001E5E09021F3160` (validated correct)
- **Key Derivation**: 
  - AES-256: MD5("Salus-001e5e09021f3160") + 16 zero bytes = 32 bytes
  - AES-128: MD5("Salus-001e5e09021f3160") = 16 bytes
- **IV**: Fixed 16-byte array (standard for legacy protocol)
- **Padding**: PKCS5Padding (PKCS7)

### 5. Hubitat Library Caching
- **Issue**: Hubitat caches loaded libraries; code changes require app reload/reinstall
- **Impact**: Multiple test cycles appeared to fail because old library version was running

---

## Working Reference: local2gateway CLI

The standalone `local2gateway.groovy` tool works correctly against the same gateway:
- Uses Apache HttpClient directly (not Hubitat's httpPost)
- Uses same `SalusCommon.groovy` library via `evaluate()`
- Same encryption/decryption logic
- Successfully authenticates and decrypts responses

**Key Difference**: 
- local2gateway: Raw HTTP, manual response handling
- Hubitat App: Platform-mediated httpPost with potential response transformation

---

## Attempted Resolutions (Chronological)

| Commit | Change | Result |
|--------|--------|--------|
| 9416e9d | Fix missing brace | Fixed compilation |
| 5090fc7 | Add `textParser: false` | Partial - still parsing as JSON |
| 5f1e84a | Add `requestContentType` | No effect |
| 2f13d91 | Change `contentType: "text/css"` | **WORKED** - stopped JSON parsing |
| 90ee543 | Handle ByteArrayInputStream | Fixed InputStream errors |
| c099e32 | Fix instanceof checks on raw response.data | Cleaner type handling |
| 73a168c | Manual ByteArrayOutputStream copy | Reliable InputStream→byte[] |
| 9e76805 | Add AES-128-CBC fallback in library | Logic added, needs reload |
| 131221e | Try `application/json` with Accept header | Regression - broke text/css fix |
| 8ef2ffc | Remove Accept header | Still broken (wrong contentType) |
| d0bba30 | Revert to `text/css` contentType | Back to working request format |
| 192a003 | Add debug logging to decryptPayload | Awaiting Hubitat reload |

---

## Current State (Commit 192a003)

### Request Configuration (Both httpPost calls)
```groovy
def params = [
    uri: "http://${gatewayIP}:80/deviceid/read",
    contentType: "text/css",          // Prevents Hubitat JSON parsing
    body: encrypted,                  // 32-byte AES encrypted payload
    headers: ["content-type":"application/json"],  // Actual header sent
    timeout: state.httpTimeout,       // 10 seconds
    textParser: false                 // Don't parse response as text
]
```

### Decryption Flow
1. Receive response (ByteArrayInputStream → byte[] via manual copy)
2. Try AES-256-CBC with 32-byte key (MD5 + zero padding)
3. If fails, try AES-128-CBC with 16-byte key (MD5 only)
4. Both currently failing with "Given final block not properly padded"

### Debug Logging Added
- First 32 bytes of response as hex
- First 200 chars as UTF-8 (shows garbage)
- AES-256 key being used (first 16 bytes hex)
- AES-128 key being used (all 16 bytes hex)
- Which decryption attempt fails

---

## Root Cause Hypotheses

### Hypothesis 1: Gateway Uses Different Protocol (Most Likely)
Per Home Assistant community research (Jordi-14/salus-it600-client):
- **Legacy AES-CBC**: UGE600, older UG800 firmware - uses MD5("Salus-{euid}") key
- **AES-CCM (newer)**: UG800 with firmware ≥20250715 - uses RC4 or different key derivation
- **Reject Frame**: 33-byte frame with trailer byte `0xAE` indicates protocol mismatch

**Our gateway may have newer firmware using AES-CCM/RC4**, not AES-CBC.

### Hypothesis 2: Response Format Mismatch
- Gateway may return base64-encoded ciphertext vs raw binary
- local2gateway might handle this differently
- Need to verify if response is base64 before decryption

### Hypothesis 3: Request/Response Protocol Difference
- Gateway may expect different endpoint, headers, or request format
- Handshake may be required before `/deviceid/read` (per newer firmware)

### Hypothesis 4: Key/IV Derivation Difference
- IV might not be fixed for this firmware
- Key derivation might include additional factors (timestamp, nonce, etc.)

---

## Next Steps

### Immediate (After Hubitat Reload)
1. **Check new debug logs** - Will show which key is used and exact failure points
2. **Verify library reload** - Ensure updated SalusCommon is running

### Short Term
1. **Test base64 decoding** - If response is base64, decode before decrypt
2. **Try zero EUID** - Some gateways accept `0000000000000000` as fallback
3. **Implement protocol detection** - Try multiple decryption methods like HA integration

### Medium Term
1. **Add AES-CCM support** - For newer UG800 firmware (requires nonce/tag parsing)
2. **Implement handshake flow** - If gateway requires HS1/HS2 handshake before data
3. **Add RC4 decryption** - For newest firmware variants

### Diagnostic Commands
```bash
# Test with local2gateway (known working)
groovy local2gateway.groovy --gw <IP> --euid 001E5E09021F3160 test-euid

# Check gateway firmware version
groovy local2gateway.groovy --gw <IP> --euid 001E5E09021F3160 info
```

---

## Files Modified Recently

### Core Application
- `apps/SalusGatewayConnector.groovy` - Main app, httpPost config, response handling

### Library
- `libs/SalusCommon.groovy` - Encryption/decryption, AES-128 fallback, debug logging

### Standalone Tool (Working)
- `local2gateway.groovy` - CLI tool using same library
- `HubitatShimLib.groovy` - HTTP/logging/state shim for standalone
- `GatewayCommunicatorLib.groovy` - Gateway communication logic

---

## Testing Checklist

- [ ] Reload app on Hubitat (required for library changes)
- [ ] Check new debug output for key values and failure details
- [ ] Verify response format (base64 vs raw binary)
- [ ] Test zero EUID fallback
- [ ] Compare request/response with local2gateway packet capture
- [ ] Determine gateway firmware version

---

*Last Updated: 2026-12-04 (Commit 192a003)*