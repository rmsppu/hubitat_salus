/**
 *  Salus Thermostat Controller - Child Application
 *  
 *  Manages a single Salus thermostat device and creates a virtual thermostat
 *  device in Hubitat that can be used by other apps like Thermostat Scheduler.
 *  
 *  This child app is created and managed by the SalusGatewayConnector parent app.
 */

 /* Id: 2e2922d */
 /* Date: 2026-12-05 21:35:14 */

 // Library functions inlined due to Hubitat library bug
 import groovy.transform.Field

 // =============================================================================
 // Thermostat Constants (radiator heating only)
 // =============================================================================
 @Field static final List<String> THERMOSTAT_PRESETS = [
     "follow_schedule",
     "permanent_hold",
     "temporary_hold",
     "standby",
     "away"
 ]

 @Field static final List<String> THERMOSTAT_MODES = ["off", "heat"]
 @Field static final List<String> THERMOSTAT_FAN_MODES = ["auto"]

 // =============================================================================
 // Version Numbers - Maintained manually or by release script
 // =============================================================================
 // COMPONENT_VERSION: Increment when THIS FILE changes (per-source-code version)
 // PACKAGE_VERSION: Increment on ANY git push (overall release version)
 @Field static final String SALUSTHERMOSTATCTRL_COMPONENT_NAME = "Salus_Thermostat_Controller app"
@Field static final String SALUSTHERMOSTATCTRL_COMPONENT_VERSION = "0.1.4"
@Field static final String SALUSTHERMOSTATCTRL_PACKAGE_VERSION = "0.1.4"
@Field static final String SALUSTHERMOSTATCTRL_BUILD_VERSION = "Salus_Thermostat_Controller app version ${SALUSTHERMOSTATCTRL_COMPONENT_VERSION} (package ${SALUSTHERMOSTATCTRL_PACKAGE_VERSION})"

def appVersion() { return "0.1.4" }

definition (
    name: "Salus Thermostat Controller",
    namespace: "Salus_for_Hubitat",
    author: "rmsppu@github.com",
    description: "Controls a Salus thermostat and creates a virtual thermostat device",
    category: "Convenience",
    parent: "Salus_for_Hubitat:Salus Gateway Connector",
    version: "0.1.4",
    appVersion: "0.1.4"
)

preferences {
    page name: "pageMain"
}

void installed() {
    log.info "${SALUSTHERMOSTATCTRL_BUILD_VERSION} installed"
    initialize()
}

void updated() {
    log.info "${SALUSTHERMOSTATCTRL_BUILD_VERSION} updated"
    // Handle debug logging settings
    if (settings.enableDebug) {
        if (settings.enablePersistentDebug) {
            log.info "Persistent debug logging enabled by user"
            state.debugEnabled = true
            unschedule("disableDebugLogging")
        } else {
            // Enable temporary debug and auto-disable after 30 minutes
            state.debugEnabled = true
            unschedule("disableDebugLogging")
            runIn(1800, "disableDebugLogging")
        }
    } else {
        // Debug logging disabled
        state.debugEnabled = false
        unschedule("disableDebugLogging")
    }
    
    log.debug "Updated Salus Thermostat Controller"
    initialize()
}

void deleted() {
    log.debug "Deleted Salus Thermostat Controller"
    cleanup()
}

/**
 * Check if debug logging is enabled (persistent or temporary)
 */
Boolean isDebugEnabled() {
    return settings?.enablePersistentDebug == true || state?.debugEnabled == true
}

/**
 * Log debug message if debug logging is enabled
 */
void debugLog(String message) {
    if (isDebugEnabled()) {
        log.debug message
    }
}

/**
 * Disable temporary debug logging (called after 30 minutes)
 */
void disableDebugLogging() {
    state.debugEnabled = false
    log.info "Enhanced debug logging auto-disabled after 30 minutes"
}

/**
 * Initialize the child application
 */
void initialize() {
    debugLog "Initializing Salus Thermostat Controller"
    
    // Get configuration from settings (set by parent app)
    def deviceId = getDeviceId()
    def deviceName = getDeviceName()
    def deviceModel = getDeviceModel()
    def parentAppId = getParentAppId()
    
    debugLog "Initializing thermostat controller for device ${deviceId} (${deviceName})"
    
    // Create the virtual thermostat device if it doesn't exist
    createOrUpdateThermostatDevice()
    
    // Set up event subscriptions if needed
    subscribeToEvents()
}

/**
 * Clean up resources when child app is deleted
 */
void cleanup() {
    log.debug "Cleaning up Salus Thermostat Controller"
    // Optionally delete the virtual thermostat device
    // deleteVirtualThermostatDevice()
}

/**
 * Page configuration (minimal for child apps)
 */
def pageMain() {
    dynamicPage(name: "pageMain", uninstall: true, install: true) {
        section("Thermostat Information") {
            paragraph "Device ID: ${getDeviceId() ?: 'not set'}"
            paragraph "Device Name: ${getDeviceName() ?: 'not set'}"
            paragraph "Device Model: ${getDeviceModel() ?: 'not set'}"
            paragraph "Parent App: ${getParentAppId() ?: 'not set'}"
            // Hidden settings set by parent app
            input "deviceId", "hidden"
            input "deviceName", "hidden"
            input "deviceModel", "hidden"
            input "parentAppId", "hidden"
            input "temperatureUnit", "hidden"
        }
        section("Status") {
            paragraph "Gateway Status: ${state.gatewayStatus ?: 'unknown'}"
            paragraph "Last Update: ${state.lastUpdate ?: 'never'}"
        }
        section("Debug Logging") {
            input "enableDebug", "bool", title: "Enable Debug Logging", 
                  description: "Enable enhanced debug logging for gateway communication, commands, and device state updates (auto-disables after 30 minutes)", 
                  defaultValue: false
            if (settings?.enableDebug) {
                paragraph "⚠️ Warning: Persistent debug logging generates significant log activity and may affect Hubitat performance."
                input "enablePersistentDebug", "bool", title: "Enable Persistent Debug Logging", 
                      description: "Keep debug logging enabled permanently (does not auto-disable after 30 minutes)", 
                      defaultValue: false
            }
        }
    }
}

/**
 * Get device ID from settings
 */
String getDeviceId() {
    return settings.deviceId
}

/**
 * Get device name from settings
 */
String getDeviceName() {
    return settings.deviceName
}

/**
 * Get device model from settings
 */
String getDeviceModel() {
    return settings.deviceModel
}

/**
 * Get parent app ID from settings
 */
String getParentAppId() {
    return settings.parentAppId
}

/**
 * Get temperature unit from settings
 */
String getTemperatureUnit() {
    return settings?.temperatureUnit ?: "C"
}

/**
 * Create or update the virtual thermostat device
 */
void createOrUpdateThermostatDevice() {
    debugLog "Creating/updating virtual thermostat device"
    
    // Check if we already have a virtual thermostat device
    String deviceLabel = "${getDeviceName() ?: 'Salus'} Thermostat"
    String expectedDni = "salus_thermostat_${getDeviceId()}"
    def existingDevice = getChildDevice(expectedDni)
    
    if (existingDevice) {
        debugLog "Virtual thermostat device already exists: ${existingDevice.displayName}"
        // Update device properties if needed
        updateVirtualThermostatDevice(existingDevice)
        // Ensure we track the DNI
        if (!state.virtualDeviceDni) {
            state.virtualDeviceDni = expectedDni
            notifyParentOfVirtualDni()
        }
    } else {
        debugLog "Creating new virtual thermostat device"
        createVirtualThermostatDevice(deviceLabel, expectedDni)
    }
}

/**
 * Create a new virtual thermostat device
 */
void createVirtualThermostatDevice(String label, String dni) {
    debugLog "Creating virtual thermostat device: ${label} with DNI: ${dni}"
    
    try {
        // Create a child device using a thermostat driver
        String deviceId = createChildDevice(
                "SalusThermostat",  // This would be the driver name
                [
                    name: label,
                    label: label,
                    deviceNetworkId: dni,
                    description: "Virtual thermostat for Salus ${getDeviceName() ?: 'device'}",
                    // Pass device-specific data via deviceData or settings
                    data: [
                        deviceId: getDeviceId(),
                        deviceName: getDeviceName(),
                        deviceModel: getDeviceModel(),
                        parentAppId: getParentAppId()
                    ]
                ]
        )
        
        if (deviceId) {
            debugLog "Successfully created virtual thermostat device: ${deviceId}"
            
            // Store the DNI for future lookups
            state.virtualDeviceDni = dni
            notifyParentOfVirtualDni()
            
            // Initialize the device state
            initializeVirtualThermostatDevice(deviceId)
        } else {
            log.error "Failed to create virtual thermostat device"
        }
    } catch (Exception e) {
        log.error "Error creating virtual thermostat device: ${e}"
    }
}

/**
 * Notify parent app of our virtual device DNI
 */
void notifyParentOfVirtualDni() {
    if (parent && state.virtualDeviceDni) {
        parent.updateVirtualDni(getDeviceId(), state.virtualDeviceDni)
    }
}

/**
 * Update an existing virtual thermostat device
 */
void updateVirtualThermostatDevice(Object device) {
    log.debug "Updating virtual thermostat device: ${device.displayName}"
    
    // Update any changed properties
    // In practice, most properties would be set at creation time
}

/**
 * Initialize the virtual thermostat device with current state
 */
void initializeVirtualThermostatDevice(String deviceId) {
    log.debug "Initializing virtual thermostat device state: ${deviceId}"
    
    def device = getChildDevice(deviceId)
    if (device) {
        // In a real implementation, we would get the current state from the parent app
        // or gateway and set the initial device attributes
        // For now, we'll set some default values
        device.setDeviceState(
                temperature: 20.0,
                heatingSetpoint: 22.0,
                thermostatMode: "heat",
                thermostatFanMode: "auto",
                supportedThermostatModes: THERMOSTAT_MODES as List,
                supportedThermostatFanModes: THERMOSTAT_FAN_MODES as List,
                availableThermostatPresets: THERMOSTAT_PRESETS as List
        )
    }
}

/**
 * Update the virtual thermostat device with new state data
 */
void updateVirtualThermostatDeviceState(Map<String, Object> stateData) {
    log.debug "Updating virtual thermostat device state: ${stateData}"
    
    String dni = state.virtualDeviceDni
    if (!dni) {
        log.warn "Virtual thermostat DNI not set"
        return
    }
    
    def thermostatDevice = getChildDevice(dni)
    
    if (thermostatDevice) {
        log.debug "Updating state for device ${thermostatDevice.deviceNetworkId}"
        
        // Update the device attributes
        thermostatDevice.setDeviceState(stateData)
    } else {
        log.warn "Virtual thermostat device not found for DNI: ${dni}"
    }
}

/**
 * Handle incoming state updates from the parent app
 */
void updateState(Map<String, Object> newState) {
    log.debug "Received state update: ${newState}"
    
    // Update our local state
    if (newState.gatewayStatus) {
        state.gatewayStatus = newState.gatewayStatus
    }
    if (newState.lastUpdate) {
        state.lastUpdate = newState.lastUpdate
    }
    
    // If we have device-specific state, update the virtual thermostat
    if (newState.temperature != null || 
        newState.heatingSetpoint != null ||
        newState.presetMode != null ||
        newState.hvacMode != null ||
        newState.hvacAction != null ||
        newState.isLocked != null) {
        
        Map<String, Object> deviceState = [:]
        if (newState.temperature != null) deviceState.temperature = newState.temperature
        if (newState.heatingSetpoint != null) deviceState.heatingSetpoint = newState.heatingSetpoint
        if (newState.presetMode != null) deviceState.presetMode = newState.presetMode
        if (newState.hvacMode != null) deviceState.thermostatMode = newState.hvacMode
        if (newState.hvacAction != null) deviceState.hvacAction = newState.hvacAction
        if (newState.isLocked != null) deviceState.isLocked = newState.isLocked
        
        updateVirtualThermostatDeviceState(deviceState)
    }
}

/**
 * Handle commands sent to the virtual thermostat device
 * 
 * This method is called when other Hubitat apps (like Thermostat Scheduler)
 * send commands to our virtual thermostat device
 */
def command(String commandName, Map<String, Object> params) {
    log.debug "Received command: ${commandName} with params ${params}"
    
    // Forward the command to the parent app to send to the gateway
    if (parent) {
        def result = parent.sendCommandToGateway(
                getDeviceId(), 
                commandName, 
                params
        )
        
        if (result && result.success) {
            log.debug "Successfully forwarded command ${commandName} to gateway"
            
            // Optionally update local state optimistically
            updateStateOptimistically(commandName, params)
            
            return result
        } else {
            log.warn "Failed to forward command ${commandName} to gateway: ${result?.error}"
            return [success: false, error: "Gateway communication failed: ${result?.error}"]
        }
    } else {
        log.error "Could not find parent app to forward command to"
        return [success: false, error: "Parent app not found"]
    }
}

/**
 * Optimistically update the local state when a command is sent
 */
void updateStateOptimistically(String commandName, Map<String, Object> params) {
    log.debug "Optimistically updating state for command ${commandName}"
    
    Map<String, Object> stateUpdate = [:]
    
    switch (commandName) {
        case "setTemperature":
            if (params.value) {
                stateUpdate.heatingSetpoint = params.value as Number
                // Also update temperature if it's a set temperature command
                stateUpdate.temperature = params.value as Number
            }
            break
            
        case "setHeatingSetpoint":
            if (params.value) {
                stateUpdate.heatingSetpoint = params.value as Number
            }
            break
            
        case "setThermostatMode":
            if (params.value) {
                stateUpdate.thermostatMode = params.value as String
            }
            break
            
        case "setThermostatFanMode":
            if (params.value) {
                stateUpdate.thermostatFanMode = params.value as String
            }
            break
            
        case "setPresetMode":
            if (params.value) {
                stateUpdate.presetMode = params.value as String
            }
            break
            
        case "setThermostatLock":
            if (params.value != null) {
                stateUpdate.isLocked = params.value as Boolean
            }
            break
    }
    
    if (!stateUpdate.isEmpty()) {
        updateState(stateUpdate)
    }
}

/**
 * Subscribe to relevant events
 */
void subscribeToEvents() {
    log.debug "Subscribing to events"
    
    // Subscribe to parent app events
    if (parent) {
        subscribe(parent, "gatewayUpdate", "handleGatewayUpdate")
    }
}

/**
 * Handle gateway update event from parent app
 */
void handleGatewayUpdate(Map<String, Object> eventData) {
    log.debug "Received gateway update event: ${eventData}"
    updateState(eventData)
}

/**
 * Handle gateway status changes from parent app
 */
void gatewayStatusChanged(String status) {
    log.debug "Gateway status changed to: ${status}"
    state.gatewayStatus = status
    // Update the virtual thermostat device to reflect gateway status
    updateVirtualThermostatDeviceState([gatewayStatus: status])
}