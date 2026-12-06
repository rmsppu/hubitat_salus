# Agent Guidance Document

This document provides comprehensive guidance for AI agents working on the Salus Hubitat Integration project.

---

## 🚨 SECURITY: SECRETS HANDLING - CRITICAL RULES

### NEVER Include Secrets in Any Persistent Location

**The following are STRICTLY PROHIBITED from being written to any file, commit, documentation, or persistent storage:**

| Secret Type | Examples | Correct Handling |
|-------------|----------|------------------|
| **EUID (End User ID)** | 16-character hex string (e.g., `aaaaaaaaaaaaaaaa`) | Use placeholder: `YOUR_EUID_HERE` |
| **API Keys / Tokens** | GitHub PAT, Hubitat access tokens | Environment variables only |
| **Passwords** | Hubitat admin password, WiFi credentials | Environment variables / secret manager |
| **Private Keys** | SSH keys, TLS certificates | Never in repo; use secure key management |
| **Device Identifiers** | MAC addresses, serial numbers, EUIDs | Placeholders in docs; runtime config only |

### Specific Rules for This Project

1. **EUID Handling**: The Salus gateway EUID (`YOUR_EUID_HERE`) is a sensitive device identifier. It must NEVER appear in:
   - Source code (`.groovy`, `.js`, `.py`, etc.)
   - Documentation (`.md`, `.txt`, `.rst`)
   - Configuration files (`.json`, `.yaml`, `.toml`)
   - Commit messages
   - Git history (use `git filter-repo` if accidentally committed)
   - Chat logs or AI conversation history
   - Test output files
   - CI/CD logs

2. **Placeholder Convention**: Always use `YOUR_EUID_HERE` (uppercase, underscores) as the placeholder in:
   - Example commands in documentation
   - Test scripts
   - Configuration templates
   - README files

3. **Runtime Configuration**: EUID and other secrets must be provided at runtime via:
   - Hubitat app settings (secure input fields)
   - Environment variables
   - User input during app configuration
   - Never hardcoded

4. **Git History Hygiene**: If any secret is accidentally committed:
   - IMMEDIATELY run `git filter-repo --replace-text replacements.txt --force`
   - Force push rewritten history: `git push origin main --force`
   - Rotate the compromised secret if possible
   - Document the incident

5. **Local Testing**: When testing with `local2gateway.groovy`:
   - Pass EUID via `--euid` command-line argument
   - Never hardcode in the script
   - Use `.env` files (gitignored) for local development

### Enforcement

- **Pre-commit hooks** should scan for patterns matching EUID format (16 hex chars)
- **CI/CD pipelines** must fail if secrets detected
- **Code reviews** must verify no secrets in changes
- **Documentation reviews** must check for placeholder usage

---

## 1. External References - Hubitat Developer Documentation

### Official Documentation
- **Hubitat Developer Portal**: https://docs2.hubitat.com/en/developer
- **Allowed Imports**: https://docs2.hubitat.com/en/developer/allowed-imports
- **Best Practices**: https://docs2.hubitat.com/en/developer/best-practices
- **App Development**: https://docs2.hubitat.com/en/developer/apps
- **Driver Development**: https://docs2.hubitat.com/en/developer/drivers
- **Library Development**: https://docs2.hubitat.com/en/developer/libraries

### Key Documentation Points for This Project

#### App Structure Requirements
- Apps must use `definition()` block with required fields: `name`, `namespace`, `author`, `description`, `category`, `version`
- Preferences defined in `preferences { page name: "pageMain" }` with `def pageMain() { dynamicPage(...) }`
- Lifecycle methods: `installed()`, `updated()`, `uninstalled()` (not `deleted()`)
- No `appButtonHandler()` - button handlers use `def buttonName() { }` directly

#### Driver Structure Requirements
- Drivers use `metadata { definition(...) { ... } }` block
- All capabilities, attributes, commands inside definition closure
- Command declarations: `command "commandName"` (no type parameters)
- Standard capabilities: "Switch", "Thermostat", "TemperatureMeasurement", "RelativeHumidityMeasurement", "Battery", "Actuator"

#### Library Requirements
- Libraries use `library(...)` block (not `class`)
- No access to `log`, `state`, `settings`, `device`, `location` objects
- No `groovy.transform.Field` - only for scripts/classes, not libraries
- Shared via `#include namespace.LibraryName` in apps/drivers
- Version field required in library block

#### HTTP API Constraints
- `httpGet`/`httpPost` are async with closure callbacks
- `textParser: false` required for binary responses
- `contentType: "text/css"` prevents Hubitat JSON parsing of responses
- Always include `timeout` parameter
- Response may be `String`, `byte[]`, or `ByteArrayInputStream`

#### Sandbox Restrictions
- No `java.lang.reflect` (except `Class.forName`)
- No `System.exit`, `System.setSecurityManager`
- No file I/O (`java.io.File`, `java.nio.file`)
- No thread creation (`Thread`, `ExecutorService`)
- Limited `java.net` - use `httpGet`/`httpPost` instead
- `groovy.transform.Field` only in libraries/scripts

---

## 2. Local (Non-Hub) Groovy Code Verification

### Prerequisites
```bash
# SDKMAN for Groovy
sdk install groovy

# Groovyc for compilation
groovyc --version
```

### Compilation Checks
```bash
# Check individual file syntax
groovyc apps/SalusGatewayConnector.groovy
groovyc apps/SalusThermostatController.groovy
groovyc apps/SalusSwitchController.groovy
groovyc drivers/SalusThermostat.groovy
groovyc drivers/SalusSwitch.groovy
groovyc libs/SalusCommon.groovy

# Check all files
find apps drivers libs -name "*.groovy" -exec groovyc {} \;
```

### Library Dependencies for Local Compilation
```bash
# Required JARs (from ~/.groovy/grapes)
# - commons-codec:commons-codec:1.15
# - org.apache.httpcomponents:httpcore:4.4.16
# - org.apache.httpcomponents:httpclient:4.5.14
# - commons-logging:commons-logging:1.2
# - groovy-all or groovy JAR

# Compile with classpath
groovyc -cp "path/to/jars/*" file.groovy
```

### Local Testing with local2gateway.groovy
```bash
# Test gateway connectivity
groovy local2gateway.groovy --gw <IP> --euid <EUID> test-ip

# Test EUID authentication
groovy local2gateway.groovy --gw <IP> --euid <EUID> test-euid

# List devices
groovy local2gateway.groovy --gw <IP> --euid <EUID> list

# Get device info
groovy local2gateway.groovy --gw <IP> --euid <EUID> info

# Send commands
groovy local2gateway.groovy --gw <IP> --euid <EUID> settemp <deviceId> 21.5
groovy local2gateway.groovy --gw <IP> --euid <EUID> off <deviceId>
groovy local2gateway.groovy --gw <IP> --euid <EUID> on <deviceId>
```

### Encryption Validation
```bash
# Test decryption with known response
groovy test_decrypt_full.groovy

# Verify key generation
groovy -e '
import java.security.MessageDigest
import groovy.transform.Field
@Field static final byte[] IV = [0x88,0xA6,0xB0,0x79,0x5D,0x85,0xDB,0xFC,0xE6,0xE0,0xB3,0xE9,0xA6,0x29,0x65,0x4B] as byte[]
def euid = "YOUR_EUID_HERE"
def md = MessageDigest.getInstance("MD5")
def key = md.digest("Salus-${euid.toLowerCase()}".getBytes())
println "MD5: ${key.collect{String.format("%02x",it)}.join(" ")}"
'
```

### Hubitat API Shim (HubitatShimLib.groovy)
- Provides synchronous `httpGet`/`httpPost` wrappers for local testing
- Implements no-op `state`, `settings`, `log`, `schedule` methods
- Used by `local2gateway.groovy` and `GatewayCommunicatorLib.groovy`

---

## 3. Version Numbering Strategy

### Three-Tier Version System

| Level | Field | When Updated | Example |
|-------|-------|--------------|---------|
| **Component** | `COMPONENT_VERSION` | Only when that specific file changes | `0.1.4` |
| **Package/Release** | `PACKAGE_VERSION` | Every GitHub push/CI build | `0.1.4` |
| **Build/Commit** | `332` | Auto-expanded by CI | `build.123` |

### Implementation in Source Files

Each Groovy file must contain:
```groovy
@Field static final String COMPONENT_NAME = "Component_Name"
@Field static final String COMPONENT_VERSION = "0.1.4"
@Field static final String PACKAGE_VERSION = "0.1.4"
@Field static final String BUILD_VERSION = "Component_Name version ${COMPONENT_VERSION} (package ${PACKAGE_VERSION})"

def appVersion() { return "0.1.4" }

// In definition/library block:
version: "0.1.4",
appVersion: "0.1.4"
```

### Files with Version Fields (9 Total)
1. `apps/SalusGatewayConnector.groovy`
2. `apps/SalusThermostatController.groovy`
3. `apps/SalusSwitchController.groovy`
4. `drivers/SalusThermostat.groovy`
5. `drivers/SalusSwitch.groovy`
6. `libs/SalusCommon.groovy`
7. `GatewayCommunicatorLib.groovy`
8. `HubitatShimLib.groovy`
9. `packageManifest.json`

### Version Consistency Rules
- **All files must have identical `COMPONENT_VERSION` and `PACKAGE_VERSION`** at release time
- `packageManifest.json` `"version"` must match
- CI/CD should verify consistency before release
- Only increment on actual changes - not on every commit

### Version Logging
```groovy
void installed() {
    log.info "${BUILD_VERSION} installed"
}

void updated() {
    log.info "${BUILD_VERSION} updated"
}
```

---

## 4. Deployment Methods

### Method 1: hubitat-deploy (Recommended for CI/CD)

**Repository**: https://github.com/gilderman/hubitat-deploy

**Installation**:
```bash
npm install -g hubitat-deploy
# or
cd hubitat-deploy && npm install && npm link
```

**Configuration** (`.hubitat.json`):
```json
{
  "host": "hubitat.local",
  "username": "admin",
  "password": "your-password",
  "appDir": "apps",
  "driverDir": "drivers",
  "libraryDir": "libs"
}
```

**Usage**:
```bash
# Run parser tests
hubitat test

# Push all changes (libraries → drivers → apps)
hubitat push

# Push specific file
hubitat push apps/SalusGatewayConnector.groovy

# Check status
hubitat status apps/SalusGatewayConnector.groovy

# Show diff
hubitat diff apps/SalusGatewayConnector.groovy

# Install app instance
hubitat install apps/SalusGatewayConnector.groovy
```

**Parser Tests** (runs automatically):
- Parses `appVersion()` from Groovy
- Parses `appVersionFLD` assignment
- Parses library block
- Parses app definition
- Parses driver metadata
- Path hints when definition missing
- Push order: library → driver → app

### Method 2: Deploy Shell Script (`./deploy`)

**Location**: Project root `/deploy`

**What it does**:
1. Runs `hubitat test` (parser tests)
2. For each directory (libs, drivers, apps):
   - Checks if file exists on hub (`hubitat status`)
   - If missing: pushes with `--force`
   - If exists: checks diff, pushes if different
   - Verifies push succeeded (`hubitat diff` returns "identical")
   - For apps: triggers `hubitat install`

**Usage**:
```bash
cd /home/bergman/Salus_for_Hubitat/hubitat_salus
./deploy
```

**Important**: Script uses `shopt -s nullglob` to handle empty directories

### Method 3: hubitat CLI Direct Commands

**Installation**:
```bash
npm install -g hubitat
# Configure
hubitat config set host hubitat.local
hubitat config set username admin
hubitat config set password your-password
```

**Common Commands**:
```bash
# List all code on hub
hubitat list

# Push single file
hubitat push apps/SalusGatewayConnector.groovy

# Force push (ignore version)
hubitat --force push apps/SalusGatewayConnector.groovy

# Check diff
hubitat diff apps/SalusGatewayConnector.groovy

# Check status
hubitat status apps/SalusGatewayConnector.groovy

# Install app
hubitat install apps/SalusGatewayConnector.groovy

# Get app source from hub
curl -s "http://hubitat/app/ajax/code?id=1184" -u "admin:password"
```

### Method 4: Web UI Manual Import

**For Apps**:
1. Go to `Apps Code` → `+Add App`
2. Paste code or use `Import` → URL to raw GitHub file
3. Click `Save`
4. Go to `Apps` → `+Add User App` → Select app

**For Drivers**:
1. Go to `Drivers Code` → `+Add Driver`
2. Paste code or use `Import`
3. Click `Save`
4. Go to `Devices` → `+Add Device` → Select driver

**For Libraries**:
1. Go to `Apps Code` (libraries stored here)
2. Use `Import` or paste
3. Reference in apps with `#include namespace.LibraryName`

### Method 5: Hubitat Package Manager (HPM)

**For Users**:
1. Install HPM app via community
2. Search for "Salus Gateway Connector"
3. Click Install

**For Developers** (Publishing):
1. Ensure `packageManifest.json` is valid
2. Tag release: `git tag v0.1.4 && git push --tags`
3. Submit PR to HubitatCommunity/hubitatpackagemanager

### Method 6: VS Code Extension

**Extension**: "Hubitat Developer" by lparks
- Install `.vsix` from GitHub releases
- Configure hub IP/credentials
- Right-click file → "Hubitat: Publish"
- Manages metadata in `.hubitat.json`

---

## 5. Deployment Verification

### After Push
```bash
# Verify source matches
hubitat diff apps/SalusGatewayConnector.groovy
# Should return: "identical"

# Check status
hubitat status apps/SalusGatewayConnector.groovy
# Should show: "on hub (app Salus Gateway Connector) [version: X] identical"
```

### After Install
1. Go to `Apps` → Find "Salus Gateway Connector"
2. Click to configure
3. Verify version in UI matches `0.1.4`
4. Check logs for `${BUILD_VERSION} installed`

### Known Platform Bug (Firmware 2.5.3.133)
**Symptom**: `hubitat push` returns success but `hubitat status` shows "source DIFFERENT"
- Source code NOT persisted to hub
- Affects EXISTING app/driver codes only
- NEW codes work correctly

**Verification**:
```bash
# Check if source actually saved
hubitat status apps/SalusGatewayConnector.groovy
# If "source DIFFERENT" after push → bug present

# Workaround: Delete and recreate
# Or use web UI Import which uses /app/saveOrUpdateJson
```

### Debugging Deployment Failures
```bash
# Verbose push
hubitat -v push apps/SalusGatewayConnector.groovy

# Check Hubitat logs
# Settings → Logs → App Logs → Salus Gateway Connector

# Verify groovyc compilation first
groovyc apps/SalusGatewayConnector.groovy
```

---

## 6. Project-Specific Workflows

### Pre-Commit Checklist
- [ ] All files compile: `find apps drivers libs -name "*.groovy" -exec groovyc {} \;`
- [ ] Version numbers consistent: `grep -r "0\.1\." apps/ drivers/ libs/ packageManifest.json`
- [ ] No syntax errors in page definitions
- [ ] Library code inlined in SalusGatewayConnector (due to platform bug)
- [ ] CHANGELOG.md updated
- [ ] Status.md updated

### Release Process
1. Update all version fields to new version (e.g., `0.1.5`)
2. Update `packageManifest.json` version
3. Update CHANGELOG.md with `[0.1.5] - YYYY-MM-DD`
4. Commit: `git commit -am "Release 0.1.5"`
5. Tag: `git tag v0.1.5 && git push --tags`
6. Run `./deploy` or `hubitat push`
6. Verify on hub

### Debugging Gateway Communication
```bash
# Test with local tool (bypasses Hubitat)
groovy local2gateway.groovy --gw <IP> --euid <EUID> test-euid --debug

# Check encryption keys match
groovy -e '
import java.security.MessageDigest
@Field static final byte[] IV = [0x88,0xA6,0xB0,0x79,0x5D,0x85,0xDB,0xFC,0xE6,0xE0,0xB3,0xE9,0xA6,0x29,0x65,0x4B] as byte[]
def euid = "YOUR_EUID_HERE"
def md = MessageDigest.getInstance("MD5")
def key256 = md.digest("Salus-${euid.toLowerCase()}".getBytes())
def key = new byte[32]
for (int i=0; i<16; i++) key[i] = key256[i]
println "AES-256 key: ${key[0..15].collect{String.format("%02x",it)}.join(" ")}"
'
```

---

## 7. Important Implementation Notes

### Encryption Implementation
- **Algorithm**: AES-256-CBC with PKCS5Padding
- **IV**: Fixed 16-byte array (legacy protocol requirement)
- **Key Derivation**: MD5("Salus-{euid.lower()}") + 16 zero bytes = 32 bytes
- **Fallback**: AES-128-CBC with 16-byte MD5 key
- **Library**: `SalusCommon.groovy` - inlined into SalusGatewayConnector

### Gateway Communication
- **Endpoint**: `http://<gateway>:80/deviceid/read` and `/deviceid/write`
- **Request**: `{"requestAttr":"readall"}` encrypted
- **Response**: Binary encrypted, 12KB+ typical
- **Headers**: `Content-Type: application/json` with `contentType: "text/css"`
- **Parser**: `textParser: false` required

### Parent-Child Architecture
- **Parent**: SalusGatewayConnector (singleInstance)
- **Children**: SalusThermostatController, SalusSwitchController
- **Tracking**: `state.deviceMap[deviceId] = [childAppId: "...", virtualDni: "..."]`
- **Communication**: Parent sends `gatewayUpdate` events via child app methods

### Device Identification
- **Thermostat**: DeviceType=100, DeviceSubType=12 (AWRT10RF/AS20WRF)
- **Switch**: DeviceType=100, DeviceSubType=128 (AKL04P pump relay)
- **Virtual DNI**: `salus_thermostat_${deviceId}`, `salus_switch_${deviceId}`

---

## 8. Troubleshooting Quick Reference

| Issue | Cause | Solution |
|-------|-------|----------|
| "Method definition not expected here" | Missing closing brace | Check method nesting |
| "Lexing failed on line 1" | Hubitat parsing binary as JSON | Use `contentType: "text/css"`, `textParser: false` |
| "No property length for InputStream" | Response is InputStream | Convert via ByteArrayOutputStream |
| "Given final block not properly padded" | Wrong key/IV or truncated data | Verify full response length, key derivation |
| Source not persisted on hub | Firmware 2.5.3.133 bug | Delete/recreate or use web UI Import |
| "Unknown error occurred" | UTF-8 BOM in request | Save without BOM, use UTF-8 no BOM |
| Version mismatch on push | Stale version token | Use `--force` or delete/recreate |
| Child device not created | Parent not tracking DNI | Check `state.deviceMap`, `addChildApp` |
| Thermostat not in Thermostat Scheduler | Missing attributes | Add `thermostatOperatingState`, `thermostatSetpoint` |

---

*This document should be updated as the project evolves. Last updated: 2026-12-06*