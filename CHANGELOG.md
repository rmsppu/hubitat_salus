# Changelog

All notable changes to the Salus Hubitat Integration project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.5] - 2026-12-06

### Fixed
- **Syntax fixes for Hubitat Groovy 2.4 parser compatibility** - Resolved multiple parsing errors that prevented app/driver installation on hub
- **SalusGatewayConnector.groovy**:
  - Inlined `isConfigured()` check (removed method to avoid parsing issues with method calls in `if` conditions)
  - Removed inline helper methods (`debugLog`, `disableDebugLogging`, `cleanup`, `isDebugEnabled`) that caused parser errors
  - Inlined `isDebugEnabled()` logic directly where used
  - Fixed `validateEuid()` to use `.size` property instead of `.length()`
  - Replaced complex boolean expressions with explicit variables in exception handler
  - Moved method definitions before first use for proper script parsing
  - Fixed safe navigation subscript operator `?.[id]` to use `.get(id)` for Groovy 2.4 compatibility
  - Removed duplicate method definitions (`installed`, `updated`, `runAutoConnectivityTests`, `testConnectionBtn`, `testEuidBtn`)
  - Inlined `BUILD_VERSION` string to avoid static field reference in static initializer (Groovy 2.4 limitation)
- **SalusThermostatController.groovy** & **SalusSwitchController.groovy**:
  - Inlined `BUILD_VERSION` string to avoid static field reference in static initializer
- **All files**: Verified parser tests pass with hubitat-deploy parser

### Changed
- **Version bumped to 0.1.5** - Consistent version numbering across all 9 Groovy files and packageManifest.json
- **Method ordering** - Helper methods moved before first use for Groovy script compatibility

### Known Limitations
- **Hubitat platform bug (firmware 2.5.3.133)**: Source code updates to existing app/driver IDs are not persisted. Workaround: delete/recreate via web UI or use HPM.
- **Library persistence**: SalusCommon library source not persisted on hub due to platform bug. Use `#include` directive; library must be manually installed.

## [0.1.4] - 2026-12-06

### Added
- **AGENT.md** - Comprehensive agent guidance document covering Hubitat developer documentation references, local Groovy verification methods, version numbering strategy, and deployment procedures
- **Per-component version numbering** - Each Groovy source file (apps, drivers, libraries) now has individual version tracking:
  - Component name and version (`COMPONENT_NAME`, `COMPONENT_VERSION`) - only changes when that specific file is modified
  - Build version (`BUILD_VERSION`) - includes component name, version, and commit number via `364` keyword expansion
  - Full version logging in `installed()`/`updated()`/`deleted()` methods showing component name, version, commit, and date
  - Format: `Salus_Gateway_Connector app version 0.1.0-build.123 (commit: 123, date: 2026-12-05)`
- **Overall release version per GitHub push** - Build script/CI pipeline must increment release version tag (e.g., `v0.1.1`, `v0.1.2`) on every push
- **Updated `Port_to_Hubitat.md`** with comprehensive version numbering requirements documentation
- **Version fields in all 8 Groovy files**: SalusCommon.groovy, SalusGatewayConnector.groovy, SalusThermostatController.groovy, SalusSwitchController.groovy, SalusThermostat.groovy, SalusSwitch.groovy, GatewayCommunicatorLib.groovy, HubitatShimLib.groovy

### Changed
- **All files version bumped to 0.1.4** - Consistent version numbering across all source files and packageManifest.json
- **SalusGatewayConnector.groovy compacted to ~550 lines** - Removed unnecessary complexity to avoid Hubitat CLI misidentifying large apps as child apps (id=0)
- **Library code inlined into SalusGatewayConnector** - Due to Hubitat platform bug (firmware 2.5.3.133) where library source code updates are not persisted
- All `installed()`/`updated()`/`deleted()` methods now log full component version strings for visibility in Hubitat web GUI and logs
- `definition` and `library` blocks now include explicit `version` field
  - Implements Hubitat API shim (`HubitatShimLib.groovy`) with synchronous HTTP, logging, state, settings, scheduling no-ops
  - Implements gateway communication logic (`GatewayCommunicatorLib.groovy`) using SalusCommon encryption by reference
  - Supports commands: `test-ip`, `test-euid`, `list`, `info`, `settemp`, `off`, `on`, `preset`, `lock`
  - Uses `SalusCommon.groovy` unmodified via `evaluate()` - meets requirement to not modify library code
  - Validated end-to-end with real Salus gateway (IP connectivity, EUID auth, device discovery, commands)
- **Updated gateway response parsing in `SalusGatewayConnector.groovy`** - Fixed `handleGatewayResponse()` to parse actual gateway response format (`id` array with DeviceType/DeviceSubType) instead of expected `climate`/`switch` maps
- **Enhanced device discovery** - Correctly identifies AWRT10RF thermostats (DeviceSubType 12) and IT600PumpWC pump relays (DeviceSubType 128) from gateway response

### Fixed
- **Fixed binary response parsing in `httpPost` calls** - Added `textParser: false` to httpPost params in `fetchGatewayData()` and `testEuidCommunication()` to prevent Hubitat from incorrectly parsing encrypted binary response as UTF-8 JSON
- **Fixed EUID test decryption in `euidTestResponseHandler()`** - Simplified response handling to match working `handleGatewayResponse()` logic; removed corrupting fallback that converted binary data to UTF-8 bytes when base64 decode failed
- **Fixed missing closing brace in `testEuidCommunication()` method** in `SalusGatewayConnector.groovy` - Method was missing closing `}` causing "Method definition not expected here" Hubitat compilation error at `euidTestResponseHandler()`
- Converted `SalusCommon.groovy` from a `class` definition to proper Hubitat `library()` format that is compatible with Hubitat's architecture
- Added AES-256-CBC encryption and decryption functions to `SalusCommon.groovy` library
- Updated `handleGatewayResponse` in `SalusGatewayConnector.groovy` to properly decrypt gateway responses using the library methods
- Removed duplicate encryption code from `SalusGatewayConnector.groovy` (now uses library functions)
- Fixed string concatenation error in `SalusGatewayConnector.groovy` - removed extra double quotes in `setThermostatLock` command payload
- Fixed typo in `SalusGatewayConnector.groovy` - changed `state.gollInterval` to `state.pollInterval` in scheduling function
- Fixed Hubitat scheduling cron expression - changed from `"*/${state.pollInterval} * * * ? * * *"` to `"0 */${state.pollInterval} * * * ?"`
- Removed invalid C preprocessor directives (`#ifdef FALSE`, `#if`, `#endif`) from `SalusSwitch.groovy` that would cause Groovy compilation errors
- Removed unused `DeviceWrapper` imports from child apps and drivers
- Fixed `getParentApp()` methods in `SalusSwitchController.groovy` and `SalusThermostatController.groovy` to correctly use Hubitat's `parent` property instead of incorrectly calling `getChildDevice()`
- Replaced generic `command()` method in device drivers with proper Hubitat capability methods (`on()`, `off()`, `refresh()` for switch; `setTemperature()`, `setHeatingSetpoint()`, `setThermostatMode()`, etc. for thermostat)
- Added `#include hubitat.SalusCommon` directives to apps and child apps for library support
- **Removed invalid `com.hubitat.app.DeviceWrapper` import from child apps** (SalusThermostatController.groovy, SalusSwitchController.groovy) - DeviceWrapper is for drivers, not apps
- **Removed logging methods from SalusCommon.groovy library** - `log` variable not available in library context
- **Fixed temperature unit conversion in library** - Removed `getTemperatureUnit()`, `convertToPreferredUnit()`, `convertFromPreferredUnit()` that depended on unavailable `settings` object; now accept `temperatureUnit` parameter
- **Fixed parent-child device tracking** - Parent app now tracks virtual device DNIs via `state.deviceMap[deviceId] = [childAppId: "...", virtualDni: "..."]`; added `updateVirtualDni()` method
- **Fixed child app device lookups** - Child apps now use explicit DNI (`salus_thermostat_${deviceId}`, `salus_switch_${deviceId}`) instead of fragile display name matching
- **Removed `groovy.transform.Field` import from drivers** - `@Field` is for libraries, not drivers
- **Added standard thermostat attributes** - Added `thermostatOperatingState` and `thermostatSetpoint` alias for Thermostat Scheduler compatibility
- **Removed non-standard `supportedSwitchOperations` attribute** from SalusSwitch driver
- **Added command retry logic with exponential backoff** - Added `executeGatewayCommandWithRetry()` with 3 retries at 5s, 15s, 30s delays
- **Created `packageManifest.json`** for Hubitat Package Manager (HPM) compatibility
- **Child apps now use library constants** - Using `SalusCommon.THERMOSTAT_PRESETS`, `THERMOSTAT_MODES`, `THERMOSTAT_FAN_MODES`
- **Explicit deviceNetworkId in child device creation** - Using `salus_thermostat_${deviceId}` and `salus_switch_${deviceId}`
- **Added input validation on parent app settings** - Validates IP/hostname format, EUID format, and poll interval bounds; blocks invalid settings from being applied
- **Added event-based parent-child communication** - Parent sends `gatewayUpdate` events; children subscribe and handle via `handleGatewayUpdate()`
- **Added comprehensive build/test documentation to drivers** - Both drivers now include communication flow diagrams and test steps
- Added logging in handleGatewayResponse to verify gateway response ID format
- Fixed `System.arraycopy()` in SalusCommon library - Replaced with manual loop for Hubitat compatibility
- Fixed Hubitat driver metadata structure - Moved all capabilities, attributes, commands, and preferences inside the `definition` closure within `metadata` block
- Fixed Hubitat driver command syntax - Removed type parameters from command declarations (e.g., `command "setTemperature"` instead of `command "setTemperature", "NUMBER"`)
- Fixed `DeviceWrapper` type errors in child apps - Removed explicit `DeviceWrapper` type declarations; Hubitat child apps don't have access to this class
- Fixed BigDecimal issue in driver initialization - Changed decimal literals to double (`22.0d`, `20.0d`) to avoid type mismatch with `setAttribute()`
- Fixed `setAttribute()` typo - Corrected `attribute()` to `setAttribute()` for gatewayStatus
- Fixed primitive double conversion for `setAttribute()` - Hubitat's `setAttribute()` requires primitive `double`, not `java.lang.Double`; added `toPrimitiveDouble()` helper method using `.doubleValue()` for all numeric `setAttribute()` calls in SalusThermostat driver
- Enhanced error handling for async HTTP callbacks - Added network timeout handling, malformed response detection, decryption failure handling, HTTP status code validation
- Improved input validation on parent app settings - Now blocks invalid settings from being applied (returns false from validateSettings, prevents initialize)
- Software retry connection logic with exponential backoff - Tracks failed connection attempts to Salus Gateway, exponential backoff (30s, 60s, 120s, 240s, 480s), pauses after 5 failures, manual reset option
- Renamed internal "circuit breaker" terminology to user-friendly terms: "retry connection to Salus Gateway", "failed connection to gateway", "polling gateway", "connection reset"
- Enhanced debug logging for gateway communication - Debug logging for connection, polling, commands, encryption/decryption, device state updates
- Auto-disabling debug logging - Debug logging auto-disables after 30 minutes unless user enables persistent mode
- Persistent debug logging option - User can enable persistent debug logging with warning about log volume and Hubitat performance impact
- Debug logging UI in parent app - Section with persistent debug toggle, auto-disable warning, temporary debug enable
- Debug logging UI in child apps - Both SalusThermostatController and SalusSwitchController have debug logging section
- Debug logging helper methods - `isDebugEnabled()`, `debugLog()`, `disableDebugLogging()` in child apps
- Temporary debug logging - Debug auto-enabled on settings update, auto-disabled after 30 minutes (1800 seconds) unless persistent mode enabled
- Connection retry logic with exponential backoff - Tracks failed connection attempts to Salus Gateway, exponential backoff (30s, 60s, 120s, 240s, 480s), pauses after 5 failures with "gateway_unreachable" status
- Manual connection reset - UI button to reset failed attempt counter and immediately retry connecting to Salus Gateway
- Enhanced gateway status tracking - New statuses: "connection_reset", "gateway_unreachable", "command_network_error", "command_http_error"
- Debug logging for gateway operations - Connection, polling, commands sent, encryption/decryption, device state updates
- User-friendly status messages - "Failed connection attempts", "Retry connection to Salus Gateway", "Polling gateway", "Reset Connection & Resume Polling"
- **Fixed `updated()` method handling of empty/null settings during install** - Added early return guard to prevent validation errors during initial app creation
- **Removed non-standard lifecycle methods** - Removed `appButtonHandler()`, `deleted()` which are not standard Hubitat app methods
- **Added null-safe checks in page definition** - Used `settings?.gatewayIP` pattern to prevent errors during install
- **Fixed version consistency** - All 9 Groovy files and packageManifest.json now at 0.1.4

## [0.1.0] - 2026-09-18

### Added
- Initial port from Home Assistant implementation to Hubitat Elevation
- Parent application: SalusGatewayConnector.groovy for gateway communication
- Child applications: SalusThermostatController.groovy and SalusSwitchController.groovy
- Device drivers: SalusThermostat.groovy and SalusSwitch.groovy
- Common library: SalusCommon.groovy with shared utilities
- AES-256-CBC encryption support for Salus gateway communication
- Configurable polling intervals
- Temperature unit conversion (Celsius/Fahrenheit)
- Support for Salus Universal Gateway (UG) 600
- Support for Salus Wireless Pump Relay Control (AKL04P)
- Support for Salus Wireless Thermostat (AWRT10RF/AS20WRF)

### Security
- EUID token stored as secure setting in Hubitat
## 0.1.7 (component bump)
- Fixed BUILD_VERSION interpolation in apps.
- Fixed cron schedule field count in SalusGatewayConnector.
- Bumped component versions for modified app files.

## 0.1.9
- Aligned all package versions and manifest to 0.1.9 for HPM.
- Fixed manifest (single releaseNotes, removed non-standard keys, added tags, minimumHEVersion 2.5.2).
- Synced BUILD_VERSION literals.

## 0.1.10
- Fixed createChildDevice namespace in Thermostat/Switch controllers.
- Aligned all package versions and manifest to 0.1.10.
