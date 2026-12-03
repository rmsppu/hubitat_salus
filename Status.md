/* Id: f0570cc */
/* Date: 2026-09-28 23:44:25 */
/* Commit: 264 */

# Status.md - Project Status for hubitat_salus

## Overview
This file tracks the high-level project status, progress, and future tasks for the Salus iT600 HomeAssistant to Hubitat port.

## Current Status: READY FOR DEPLOYMENT (2026-12-02)

All critical and high-priority issues from the code review have been resolved. The codebase is now ready for deployment to Hubitat Elevation.

## Completed Work Summary

### Core Implementation Complete
- ✅ Project structure established: apps/, drivers/, libs/
- ✅ Parent app (SalusGatewayConnector) with HTTP infrastructure
- ✅ Child apps: SalusThermostatController, SalusSwitchController
- ✅ Device drivers: SalusThermostat, SalusSwitch (Status Only)
- ✅ Common library: SalusCommon with AES-256-CBC encryption
- ✅ Package manifest for Hubitat Package Manager (HPM)
- ✅ README.md with proper attribution

### Encryption & Communication
- ✅ AES-256-CBC encryption/decryption with MD5-derived key from EUID
- ✅ Fixed IV as specified by Salus firmware
- ✅ PKCS5/PKCS7 padding
- ✅ Async HTTP POST to gateway endpoints (/deviceid/read, /deviceid/write)
- ✅ Response decryption in handleGatewayResponse callback
- ✅ Handle both String and byte[] response.data types (Hubitat version compatibility)

### Critical Bug Fixes (All Resolved)
1. ✅ Invalid `DeviceWrapper` import removed from child apps
2. ✅ Library logging methods removed (no `log` in library context)
3. ✅ `getTemperatureUnit()` moved from library to parent app
4. ✅ Parent app uses DNI (not child app ID) for `getChildDevice()`
5. ✅ Child apps use explicit DNI for device lookup
6. ✅ Child app preferences include required hidden settings
7. ✅ `@Field` imports removed from drivers
8. ✅ Standard thermostat attributes added (thermostatOperatingState, thermostatSetpoint)
9. ✅ Non-standard switch attributes removed
10. ✅ Command retry logic with exponential backoff
11. ✅ Input validation on parent app settings
12. ✅ Library constants used consistently
13. ✅ Explicit deviceNetworkId in child device creation
14. ✅ Event-based parent-child communication (sendEvent/subscribe)
15. ✅ Standard driver API (updateState) for child-to-driver communication
16. ✅ Temperature unit conversion accepts unit as parameter

### New Features Added (2026-12-02 Session)
- ✅ `scheduleStatusPolling()` - supports all poll intervals via runEveryXMinutes/cron
- ✅ `pollGatewayStatus()` - calls fetchGatewayData()
- ✅ `testIpConnectivity()` - async HTTP GET connectivity test
- ✅ `testEuidCommunication()` - encrypted communication test
- ✅ Circuit breaker with 1-hour auto-recovery
- ✅ Configurable HTTP timeout (5-30 seconds)
- ✅ Configurable temperature unit (C/F)
- ✅ Command confirmation logic (decrypts and parses gateway response)
- ✅ Defensive gateway response parsing (handles Map and List formats)
- ✅ Helper methods for deviceMap consistency (getDeviceInfo, setDeviceInfo, removeDeviceInfo)
- ✅ logEnable preference in drivers for production logging control

### Code Quality
- ✅ All GitHub expansion keywords (f0570cc, 2026-09-28 23:44:25, 264) in all source files
- ✅ Unused imports removed
- ✅ Defensive null checks throughout
- ✅ Self-documenting code with comprehensive comments
- ✅ Build/test documentation in drivers

## File Structure
```
hubitat_salus/
├── apps/
│   ├── SalusGatewayConnector.groovy    # Parent app (~990 lines)
│   ├── SalusThermostatController.groovy # Child app (~470 lines)
│   └── SalusSwitchController.groovy      # Child app (~345 lines)
├── drivers/
│   ├── SalusThermostat.groovy            # Virtual thermostat driver (~370 lines)
│   └── SalusSwitch.groovy                  # Virtual switch driver (~222 lines)
├── libs/
│   └── SalusCommon.groovy                  # Shared utilities library (~280 lines)
├── packageManifest.json                    # HPM manifest
├── README.md
├── Port_to_Hubitat.md
├── TODO.md
├── newTODO.md
├── CHANGELOG.md
├── ATTRIBUTION.md
└── .gitignore
```

## Known Limitations
- Polling is async; status updates happen in callbacks
- Initial device state uses defaults until gateway sync completes
- Full gateway response format verification requires live gateway
- Test gateway available at hostname `salus-gateway` with EUID `001xxxxx`

## Next Steps for Deployment
1. Upload to Hubitat:
   - SalusCommon.groovy → Libraries Code
   - Apps (3 files) → Apps Code
   - Drivers (2 files) → Drivers Code
2. Install and configure parent app with gateway hostname and EUID
3. Test connection: HTTP POST, encryption, response parsing
4. Verify device discovery and child app creation
5. Test thermostat commands via Thermostat Scheduler
6. Test switch status updates

## Future Enhancements (Post-Deployment)
- Add more comprehensive error handling for edge cases
- Implement device firmware version detection
- Add support for additional Salus device types (stubs exist)
- Create Hubitat dashboard template
- Add integration tests with mock gateway