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

### Completed Core Implementation
- [x] Project structure established: apps/, drivers/, libs/
- [x] Port_to_Hubitat.md resolved merge conflict
- [x] Framework created with HTTP infrastructure
- [x] AES-256-CBC encryption implemented (in SalusCommon library)
- [x] Child applications: SalusThermostatController.groovy, SalusSwitchController.groovy
- [x] Device drivers: SalusThermostat.groovy, SalusSwitch.groovy
- [x] Common library: SalusCommon.groovy (proper Hubitat library format)
- [x] README.md updated with proper attribution
- [x] Package manifest for HPM (packageManifest.json)

### Encryption & HTTPS Implementation
- [x] `generateEncryptionKey()` - MD5("Salus-{euid.lower()}") derivation
- [x] `encryptPayload()` - AES-256-CBC with PKCS5 padding
- [x] `decryptPayload()` - Decrypts gateway responses
- [x] `fetchGatewayData()` - Async HTTP POST to `/deviceid/read`
- [x] `handleGatewayResponse()` - Async HTTP response handler with decryption
- [x] `executeGatewayCommand()` - Maps commands to gateway API
- [x] Command mappings: setTemperature, setPresetMode, setThermostatLock, turnOnSwitch, turnOffSwitch, setHeatingSetpoint, setThermostatMode, setThermostatFanMode, setHoldMode

### Critical Bug Fixes (All DONE)
1. ✅ Invalid Import: `com.hubitat.app.DeviceWrapper` in Child Apps - Removed
2. ✅ Library Logging Methods Reference Undefined `log` - Removed from library
3. ✅ Library Method `getTemperatureUnit()` Uses `settings` - Moved to parent app
4. ✅ Parent App Uses `getChildDevice(appId)` with Child App ID - Now uses DNI
5. ✅ Child Apps Use Fragile Device Lookup - Now uses explicit DNI
6. ✅ Child Apps Call `updateSetting()` on Non-Existent Settings - Added hidden prefs
7. ✅ Invalid Import: `groovy.transform.Field` in Drivers - Removed
8. ✅ Thermostat Driver Missing Standard Attributes - Added thermostatOperatingState, thermostatSetpoint
9. ✅ Switch Driver Non-Standard Attribute - Removed supportedSwitchOperations
10. ✅ Error Handling for Async HTTP - Added timeout, retry, circuit breaker
11. ✅ Input Validation on Parent App Settings - Added validation in updated()
12. ✅ Library Constants Not Used Consistently - Now using SalusCommon constants
13. ✅ Missing Explicit deviceNetworkId - Added in both child apps
14. ✅ No Retry Logic for Failed Commands - Added executeGatewayCommandWithRetry()
15. ✅ Missing Package Manifest for HPM - Created packageManifest.json
16. ✅ Missing Build/Test Documentation in Drivers - Added comprehensive comments
17. ✅ Parent-Child Communication Event Subscription - Added sendEvent/subscribe
18. ✅ Child App → Driver Communication - Uses standard updateState()
19. ✅ Temperature Unit Conversion in Library - Now accepts unit parameter
20. ✅ Missing JsonSlurper Import - Added to parent app
21. ✅ Async HTTP Response Data Type Handling - Handles String and byte[]
22. ✅ scheduleStatusPolling() - Implemented with runEveryXMinutes/cron
23. ✅ pollGatewayStatus() - Implemented calling fetchGatewayData()
24. ✅ testIpConnectivity() and testEuidCommunication() - Fully implemented
25. ✅ Child App getParentApp() Pattern - Uses `parent` property directly
26. ✅ Temperature Unit Handling Consistency - Passed via settings to child apps
27. ✅ state.deviceMap Structure Consistency - Added helper methods
28. ✅ Command Confirmation Logic - Decrypts and verifies gateway response
29. ✅ Gateway Response Defensive Parsing - Handles Map/List formats with logging
30. ✅ Unused Imports - Removed groovy.transform.Field from all files
31. ✅ Inconsistent Logging Levels - Added logEnable preference to drivers
32. ✅ Missing Null Checks - Added defensive ?. checks throughout
33. ✅ Circuit Breaker with Auto-Recovery - 1-hour auto-recovery timer
34. ✅ Configurable Timeouts - Added httpTimeout setting (5-30s)

### Test Gateway Available
- Hostname: `salus-gateway`
- EUID: `001xxxxx` (obfuscated for privacy)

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

## Next Steps (Ready for Testing)

### Phase 1: Deploy to Hubitat
1. Upload SalusCommon.groovy as a library (Libraries Code)
2. Upload SalusGatewayConnector.groovy, SalusThermostatController.groovy, SalusSwitchController.groovy as app code (Apps Code)
3. Upload SalusThermostat.groovy, SalusSwitch.groovy as driver code (Drivers Code)
4. Install and configure parent app with gateway IP "salus-gateway" and EUID "001xxxxx"
5. Parent app will discover devices and create child apps automatically

### Phase 2: Test Connection
1. Verify HTTP POST to gateway works
2. Verify encryption produces valid requests
3. Verify response parsing and decryption
4. Test connectivity test buttons in UI
5. Test command execution (setTemperature, etc.)

### Phase 3: Verify Device Operation
1. Test Thermostat Scheduler integration
2. Test thermostat mode changes
3. Test switch status updates from relay zones
4. Verify polling and auto-recovery

## Known Limitations
- Polling is async, status updates happen in callbacks
- Initial device state uses defaults until gateway sync completes
- Full gateway response format verification requires live gateway