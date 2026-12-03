/* Id: f0570cc */
/* Date: 2026-09-28 23:44:25 */
/* Commit: 264 */

# TODO.md - Plan for Porting Salus HomeAssistant Integration to Hubitat

## Overview
This project ports the Salus iT600 HomeAssistant integration to Hubitat Elevation.
The original HomeAssistant Python code is available in `/home/bergman/Salus_for_Hubitat/salus-it600-client/`.
Hubitat-specific examples are available in `/home/bergman/Salus_for_Hubitat/Example_Hubitat_Projects/`.

## Supported Devices (Limited Scope)
- Salus Universal Gateway (UG) 600
- Salus Wireless Pump Relay Control (4 Zone) model AKL04P
- Salus Wireless Thermostat model AWRT10RF or AS20WRF

## Key Clarifications
- Communication is local LAN only (no cloud fallback)
- Initial scope: thermostat support for radiator/baseboard heating only
- All pump control must go through Salus Gateway
- Virtual thermostat devices must be accessible by Thermostat Scheduler

## Current Status - 2026-12-02

### All Critical and High Priority Issues RESOLVED ✓
The codebase is now **READY FOR DEPLOYMENT** to Hubitat Elevation.

### Recently Completed (2026-12-02 Session)
- [x] Added missing `groovy.json.JsonSlurper` import (Issue 21)
- [x] Fixed async HTTP response data type handling (Issue 22)
- [x] Added required settings to child app preferences (Issue 23)
- [x] Implemented `scheduleStatusPolling()` method (Issue 24)
- [x] Implemented `pollGatewayStatus()` method (Issue 25)
- [x] Implemented connectivity test methods (Issue 26)
- [x] Fixed child app `getParentApp()` pattern (Issue 27)
- [x] Added command confirmation logic (Issue 30)
- [x] Added defensive gateway response parsing (Issue 31)
- [x] Removed duplicate constants, use library constants (Issue 32)
- [x] Removed unused imports (Issue 36)
- [x] Fixed inconsistent logging levels in drivers (Issue 37)
- [x] Added defensive null checks (Issue 38)
- [x] Added circuit breaker with auto-recovery (Issue 35)
- [x] Made timeouts configurable (Issue 34)
- [x] Consistent temperature unit handling (Issue 28)
- [x] Fixed state.deviceMap structure consistency (Issue 29)

### Previously Completed (2026-09-27 Session)
- [x] Converted `SalusCommon.groovy` from invalid class definition to proper Hubitat library format
- [x] Moved AES-256-CBC encryption/decryption from parent app to library (reusable)
- [x] Removed invalid `DeviceWrapper` import from parent app (invalid for apps)
- [x] Fixed parent-child communication: changed `getChildDevice()` to `parent` property access in child apps
- [x] Replaced generic `command()` method in drivers with proper Hubitat capability methods
- [x] Removed invalid C preprocessor directives (`#ifdef FALSE`) from SalusSwitch.groovy
- [x] Added response decryption in `handleGatewayResponse()` callback
- [x] Updated `fetchGatewayData()` to return null (async operation, data processed in callback)
- [x] Added `#include hubitat.SalusCommon` directives to all apps
- [x] Removed duplicate encryption code from parent app
- [x] Added `groovy.json.JsonSlurper` import to parent app for response parsing
- [x] Fixed string concatenation errors in gateway command payloads
- [x] Project structure established: apps/, drivers/, libs/
- [x] Port_to_Hubitat.md resolved merge conflict
- [x] Framework created with HTTP infrastructure
- [x] AES-256-CBC encryption implemented
- [x] Child applications: SalusThermostatController.groovy, SalusSwitchController.groovy
- [x] Device drivers: SalusThermostat.groovy, SalusSwitch.groovy
- [x] Common library: SalusCommon.groovy (now properly formatted as Hubitat library)
- [x] README.md updated with proper attribution
- [x] Package manifest for HPM created (packageManifest.json)
- [x] Standard thermostat attributes added (thermostatOperatingState, thermostatSetpoint)
- [x] Non-standard switch attribute removed
- [x] Command retry logic with exponential backoff
- [x] Input validation on parent app settings
- [x] Library constants used consistently
- [x] Explicit deviceNetworkId in child device creation
- [x] Event-based parent-child communication (sendEvent/subscribe)
- [x] Standard driver API (updateState) for child-to-driver communication
- [x] Temperature unit conversion accepts unit as parameter
- [x] Build/test documentation in drivers

### Test Gateway Available
Hostname: `salus-gateway`
EUID: `001xxxxx` (obfuscated for privacy)

## Technical Reference

### Salus Gateway API
```
Endpoint: http://{host}:80/deviceid/{command}
Method: POST
Headers: Content-Type: application/json
Body: Encrypted bytes (raw, not base64 encoded)

Encryption:
- Key: MD5("Salus-{euid.lower()}") + 16 zero bytes (32 bytes total)
- IV: 16-byte fixed value (0x88, 0xA6, 0xB0, 0x79, 0x5D, 0x85, 0xDB, 0xFC,
                0xE6, 0xE0, 0xB3, 0xE9, 0xA6, 0x29, 0x65, 0x4B)
- Mode: AES-256-CBC
- Padding: PKCS5/PKCS7

Commands:
- read + {"requestAttr": "readall"} → List all devices
- write + {"requestAttr": "write", "id": [{...}]} → Send command
```

## File Structure
```
hubitat_salus/
├── apps/
│   ├── SalusGatewayConnector.groovy    # Parent app with HTTP implementation
│   ├── SalusThermostatController.groovy # Child app
│   └── SalusSwitchController.groovy      # Child app
├── drivers/
│   ├── SalusThermostat.groovy            # Virtual thermostat driver
│   └── SalusSwitch.groovy                  # Virtual switch driver
├── libs/
│   └── SalusCommon.groovy                  # Shared utilities library
├── packageManifest.json                    # HPM manifest
├── README.md
├── Port_to_Hubitat.md
├── TODO.md
├── newTODO.md
├── Status.md
├── CHANGELOG.md
├── ATTRIBUTION.md
└── .gitignore
```

## Development Notes

### Hubitat Conventions
- All Groovy files follow Hubitat conventions (no class definitions, use metadata blocks)
- Apps use `definition` blocks, drivers use `metadata` blocks
- Libraries use `library()` directive with name, namespace, author, description, version, importUrl
- Library inclusion uses `#include hubitat.SalusCommon` (namespace.name format)
- Parent-child apps communicate via the `parent` property in child apps
- Device drivers use capability command methods (e.g., `def on()`, `def setTemperature(Number)`)
- All imports must be from Hubitat's allowed imports list: https://docs2.hubitat.com/en/developer/allowed-imports

### Key Design Decisions
- Status display only for virtual switch devices (no direct control from Hubitat)
- Thermostat driver accepts commands but forwards them through child app to parent to gateway
- Temperature values are stored in Celsius internally (gateway native format)
- Polling uses scheduled cron expressions via Hubitat's `schedule()` method
- EUID token stored as secure setting in Hubitat (encrypted in hub state)

### File Dependencies
- Parent app imports SalusCommon library (`#include hubitat.SalusCommon`)
- Child apps import SalusCommon library
- Drivers do NOT currently import the library (they communicate via events only)
- All apps reference specific driver names: "SalusThermostat" and "SalusSwitch (Status Only)"
  These names must match the driver names in Apps Code exactly

## Next Steps (Ready for Testing)

### Deploy to Hubitat
1. Upload SalusCommon.groovy as a library (Libraries Code)
2. Upload SalusGatewayConnector.groovy, SalusThermostatController.groovy, SalusSwitchController.groovy as app code (Apps Code)
3. Upload SalusThermostat.groovy, SalusSwitch.groovy as driver code (Drivers Code)
4. Install and configure parent app with gateway hostname "salus-gateway" and EUID "001xxxxx"
5. Parent app will discover devices and create child apps automatically

### Test Connection
1. Verify HTTP POST to gateway works
2. Verify encryption produces valid requests
3. Verify response parsing and decryption
4. Test connectivity test buttons in UI
5. Test command execution (setTemperature, etc.)

### Verify Device Operation
1. Test Thermostat Scheduler integration
2. Test thermostat mode changes
3. Test switch status updates from relay zones
4. Verify polling and auto-recovery

## Known Limitations
- Polling is async, status updates happen in callbacks
- Initial device state uses defaults until gateway sync completes
- Full gateway response format verification requires live gateway