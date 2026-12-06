/**
 *  Salus Gateway Connector - Parent Application
 *  
 *  Connects to Salus Universal Gateway and manages child devices
 *  for thermostats, relay zones, and other Salus devices.
 *  
 *  Based on Hubitat integration patterns from:
 *  - Home Assistant Salus iT600 Integration
 *  - CoCoHue - Hue Bridge Integration
 */

/* Id: ab7aae2 */
/* Date: 2026-12-05 19:50:38 */

#include Salus_for_Hubitat.SalusCommon

import groovy.json.JsonSlurper

// =============================================================================
// Version Numbers - Maintained manually or by release script
// =============================================================================
// COMPONENT_VERSION: Increment when THIS FILE changes (per-source-code version)
// PACKAGE_VERSION: Increment on ANY git push (overall release version)
@Field static final String SALUSGATEWAY_COMPONENT_NAME = "Salus_Gateway_Connector app"
@Field static final String SALUSGATEWAY_COMPONENT_VERSION = "0.1.1"
@Field static final String SALUSGATEWAY_PACKAGE_VERSION = "0.1.1"
@Field static final String SALUSGATEWAY_BUILD_VERSION = "Salus_Gateway_Connector app version ${SALUSGATEWAY_COMPONENT_VERSION} (package ${SALUSGATEWAY_PACKAGE_VERSION})"

// For hubitat-deploy version parsing
def appVersion() { return "0.1.1" }

@Field static final Integer POLL_INTERVAL_MINUTES = 5
@Field static final Integer MAX_COMMAND_RETRIES = 3
@Field static final List<Integer> COMMAND_RETRY_DELAYS = [5, 15, 30]  // seconds

definition (
    name: "Salus Gateway Connector",
    namespace: "Salus_for_Hubitat",
    author: "rmsppu@github.com",
    description: "Connects to Salus Universal Gateway to manage thermostats and relay zones",
    category: "Convenience",
    menu: "Integrations",
    version: "0.1.1",
    appVersion: "0.1.1"
)

preferences {
    page name: "pageMain"
}

void installed() {
    log.info "${SALUSGATEWAY_BUILD_VERSION} installed"
    initialize()
}

void updated() {
    log.info "${SALUSGATEWAY_BUILD_VERSION} updated"
    if (settings.resetConnection) {
        log.info "Manual connection reset requested - resetting failed attempt counter"
        state.failedConnectionAttempts = 0
        setGatewayStatus("connection_reset")
        runIn(1, "pollGatewayStatus")
        return
    }
    
    // Handle debug logging settings
    if (settings.enableDebug) {
        if (settings.enablePersistentDebug) {
            log.info "Persistent debug logging enabled by user"
            state.debugEnabled = true
            unschedule("disableDebugLogging")
        } else {
            state.debugEnabled = true
            unschedule("disableDebugLogging")
            runIn(1800, "disableDebugLogging")
        }
    } else {
        state.debugEnabled = false
        unschedule("disableDebugLogging")
    }
    
        // Validate EUID format first - if invalid, don't proceed and keep page open
        log.debug "Validating EUID: '${settings.euidToken}' (length: ${settings.euidToken?.length() ?: 0})"
        String euidError = validateEuid(settings.euidToken)
        if (euidError) {
            log.error "EUID validation failed: ${euidError}"
            // Force page refresh to show validation error
            runIn(1, "refreshPage")
            return  // Don't proceed, validator error will be shown by Hubitat
        } else {
            log.debug "EUID validation passed"
        }
    
    // Auto-run connectivity tests in sequence during installation/update
    // Only run if we have gateway IP and EUID
    if (settings.gatewayIP && settings.euidToken) {
        runAutoConnectivityTests()
        return  // Don't initialize yet - async callbacks will handle it
    }
    
    // If we already have test results from previous run, check them
    if (!state.testConnectionResult?.success) {
        log.error "Cannot initialize: IP connectivity test has not passed"
        return
    }
    if (!state.euidTestResult?.success) {
        log.error "Cannot initialize: EUID/Logical communication test has not passed"
        return
    }
    
    if (!validateSettings()) {
        log.error "Settings validation failed - not applying invalid settings"
        return
    }
    initialize()
}

/**
 * Auto-run connectivity tests in sequence during installation/update
 * Runs: 1) IP connectivity test, 2) EUID test (only if IP test passes)
 * Results stored in state for UI display and initialization check
 */
void runAutoConnectivityTests() {
    log.info "Running auto connectivity tests..."
    // Clear previous results
    state.testConnectionResult = null
    state.euidTestResult = null
    // Run IP connectivity test first
    testIpConnectivity(settings.gatewayIP)
    // EUID test will be triggered from ipConnectivityResponseHandler if IP test passes
}

/**
 * Handler for "Test IP Connectivity" button
 * Called when the button is clicked (type: "button" with submitOnChange: false)
 */
void testConnectionBtn() {
    log.info "IP connectivity test requested via button"
    testIpConnectivity(settings.gatewayIP)
    // Async callback will set state, page will refresh automatically
}

/**
 * Handler for "Test EUID / Logical Communication" button
 * Called when the button is clicked (type: "button" with submitOnChange: false)
 */
void testEuidBtn() {
    log.info "EUID/Logical communication test requested via button"
    testEuidCommunication(settings.gatewayIP, settings.euidToken)
    // Async callback will set state, page will refresh automatically
}

/**
 * Validate EUID token format
 * Checks: 16 hex chars, valid hex chars, not all same char
 * Returns error message string on failure, null on success (Hubitat validator pattern)
 */
String validateEuid(String value) {
    log.debug "validateEuid called with value: '${value}' (length: ${value?.length() ?: 0})"
    if (!value) {
        return "EUID is required"
    }
    def len = value.length()
    if (len != 16) {
        return "EUID must be exactly 16 characters (got ${len})"
    }
    if (!value.matches(/^[0-9A-Fa-f]{16}$/)) {
        return "EUID must contain only hex characters (0-9, A-F)"
    }
    // Check not all same character
    def firstChar = value.charAt(0)
    boolean allSame = true
    int idx = 1
    while (idx < value.size()) {
        def c = value.charAt(idx)
        if (c != firstChar) {
            allSame = false
            break
        }
        idx++
    }
    if (allSame) {
        return "EUID cannot be all the same character"
    }
    return null  // Valid
}

/**
 * Hubitat app button handler - routes button clicks to appropriate methods
 * @param buttonName The name of the button that was clicked
 */
void appButtonHandler(String buttonName) {
    log.debug "Button clicked: ${buttonName}"
    switch (buttonName) {
        case "testConnectionBtn":
            testConnectionBtn()
            break
        case "testEuidBtn":
            testEuidBtn()
            break
        default:
            log.warn "Unknown button: ${buttonName}"
    }
}

void deleted() {
    cleanup()
}

/**
 * Validate settings on update
 * Returns true if valid, false if invalid
 */
Boolean validateSettings() {
    Boolean valid = true
    
    if (settings.gatewayIP) {
        // Basic IP/hostname validation
        def ipPattern = /^(\d{1,3}\.){3}\d{1,3}$/
        def hostnamePattern = /^([a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}$/
        if (!settings.gatewayIP.matches(ipPattern) && !settings.gatewayIP.matches(hostnamePattern)) {
            log.warn "Gateway IP/hostname format may be invalid: ${settings.gatewayIP}"
            valid = false
        }
    } else {
        log.warn "Gateway IP/hostname is required"
        valid = false
    }
    
    if (settings.euidToken) {
        // EUID should be 16 hex characters
        def euidPattern = /^[0-9A-Fa-f]{16}$/
        if (!settings.euidToken.matches(euidPattern)) {
            log.warn "EUID token format may be invalid (expected 16 hex chars): ${settings.euidToken}"
            valid = false
        }
    } else {
        log.warn "EUID token is required"
        valid = false
    }
    
    if (settings.pollInterval) {
        def validIntervals = [1, 2, 5, 10, 15, 30]
        if (!validIntervals.contains(settings.pollInterval as Integer)) {
            log.warn "Invalid poll interval: ${settings.pollInterval}, using default"
            settings.pollInterval = POLL_INTERVAL_MINUTES
        }
    }
    
    if (settings.httpTimeout) {
        def validTimeouts = [5, 10, 15, 20, 30]
        if (!validTimeouts.contains(settings.httpTimeout as Integer)) {
            log.warn "Invalid HTTP timeout: ${settings.httpTimeout}, using default"
            settings.httpTimeout = 10
        }
    }
    
    if (settings.temperatureUnit) {
        def validUnits = ["C", "F"]
        if (!validUnits.contains(settings.temperatureUnit)) {
            log.warn "Invalid temperature unit: ${settings.temperatureUnit}, using default"
            settings.temperatureUnit = "C"
        }
    }
    
    return valid
}

void initialize() {
    unschedule()
    
    if (!state.gatewayIP) state.gatewayIP = ""
    if (!state.euidToken) state.euidToken = ""
    if (!state.pollInterval) state.pollInterval = POLL_INTERVAL_MINUTES
    if (!state.httpTimeout) state.httpTimeout = 10
    if (!state.temperatureUnit) state.temperatureUnit = "C"
    if (!state.deviceMap) {
        state.deviceMap = new HashMap()
    }
    // deviceMap structure: [deviceId: [childAppId: "...", virtualDni: "..."]]
    // Reset failure tracking on re-initialization
    state.failedConnectionAttempts = 0
    
    if (isConfigured()) {
        connectToGateway()
        scheduleStatusPolling()
    }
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

void cleanup() {
    unschedule()
    disconnectFromGateway()
}

Boolean isConfigured() {
    return state.gatewayIP?.trim() && state.euidToken?.trim()
}

/**
 * Get temperature unit preference from Hubitat settings.
    * Returns "F" for Fahrenheit, "C" for Celsius.
    */
   String getTemperatureUnit() {
       return settings?.temperatureUnit ?: "C"
   }

   def pageMain() {
       dynamicPage(name: "pageMain", uninstall: true, install: true) {
           section("Salus Gateway Configuration") {
               input "gatewayIP", "string", title: "Gateway IP Address", 
                     description: "IP or hostname of your Salus UG600 gateway", 
                     required: true
           input "euidToken", "string", title: "EUID Token", 
                 description: "EUID from gateway label (16 hex characters: 0-9, A-F)", 
                 required: true, secure: true,
                 validator: "validateEuid"
               input "pollInterval", "enum", title: "Polling Interval (minutes)", 
                     options: [1:"1 min", 2:"2 min", 5:"5 min", 10:"10 min", 15:"15 min", 30:"30 min"],
                     defaultValue: 5
               input "httpTimeout", "enum", title: "HTTP Request Timeout (seconds)", 
                     options: [5:"5 sec", 10:"10 sec", 15:"15 sec", 20:"20 sec", 30:"30 sec"],
                     defaultValue: 10
               input "temperatureUnit", "enum", title: "Temperature Unit", 
                     options: ["C":"Celsius (°C)", "F":"Fahrenheit (°F)"],
                     defaultValue: "C"
               // Test IP connectivity button
               if (settings.gatewayIP) {
                   input "testConnectionBtn", "button", title: "Test IP Connectivity", 
                         description: "Test basic IP connectivity to the Salus Gateway (ping + HTTP GET)", 
                         submitOnChange: false,
                         required: false
               }
               // Show IP test result immediately below button
               if (state.testConnectionResult) {
                   if (state.testConnectionResult.success) {
                       paragraph "✅ IP connectivity test successful"
                   } else {
                       paragraph "❌ IP connectivity test failed: ${state.testConnectionResult.message} [${state.testConnectionResult.failureLayer ?: 'unknown'}]"
                   }
               }
           }
           section("EUID / Logical Communication Test") {
               // Test EUID/logical connectivity button
               if (state.testConnectionResult?.success && settings.euidToken) {
                   input "testEuidBtn", "button", title: "Test EUID / Logical Communication", 
                         description: "Test full encrypted communication with the Salus Gateway using the provided EUID", 
                         submitOnChange: false,
                         required: false
               }
               // Show EUID test result immediately below button
               if (state.euidTestResult) {
                   if (state.euidTestResult.success) {
                       paragraph "✅ EUID test successful"
                   } else {
                       paragraph "❌ EUID test failed: ${state.euidTestResult.message} [${state.euidTestResult.failureLayer ?: 'unknown'}]"
                   }
               }
           }
           section("Connection Status") {
               paragraph "Status: ${state.gatewayStatus ?: 'unknown'}"
               paragraph "Devices: ${state.deviceMap?.size() ?: 0}"
                def attempts = state.failedConnectionAttempts
                if (attempts) {
                    def isPositive = attempts.isPositive()
                    if (isPositive) {
                        paragraph "Failed connection attempts: ${state.failedConnectionAttempts}"
                    }
                }
               if (state.gatewayStatus == "gateway_unreachable") {
                   paragraph "Unable to reach Salus Gateway - automatic polling paused"
                   input "resetConnection", "bool", title: "Reset Connection & Resume Polling", 
                         description: "Reset the failed attempt counter and immediately retry connecting to the Salus Gateway", 
                         defaultValue: false
               }
           }
           section("Debug Logging") {
               input "enableDebug", "bool", title: "Enable Debug Logging", 
                     description: "Enable enhanced debug logging for gateway communication, encryption, and device state updates (auto-disables after 30 minutes)", 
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
 * Fetch gateway data (async HTTP call)
 */
def fetchGatewayData() {
    if (!isConfigured()) return null
    
    log.debug "Fetching from ${state.gatewayIP}"
    
    try {
        String requestBody = '{"requestAttr": "readall"}'
        byte[] encrypted = encryptPayload(requestBody, state.euidToken)
        
// Async HTTP call - response is handled in handleGatewayResponse callback
        // Return null to indicate data is being fetched asynchronously
        def params = [
            uri: "http://${state.gatewayIP}:80/deviceid/read",
            contentType: "text/css",
            body: encrypted,
            headers: ["content-type":"application/json"],
            timeout: state.httpTimeout,
            textParser: false
        ]
        httpPost(params) { response ->
            handleGatewayResponse(response)
        }
        
        return null  // Data is fetched asynchronously, actual processing in handleGatewayResponse
    } catch (e) {
        log.error "Error: ${e}"
        return null
    }
}

void handleGatewayResponse(response) {
    log.debug "Response status: ${response.status}"
    
    // Handle HTTP-level errors
    if (response.status < 0) {
        log.error "Network error: ${response.errorMessage ?: 'Unknown network error'}"
        setGatewayStatus("network_error")
        scheduleRetryPoll()
        return
    }
    
    if (response.status != 200) {
        log.warn "Unexpected HTTP status: ${response.status}"
        setGatewayStatus("http_error_${response.status}")
        scheduleRetryPoll()
        return
    }
    
    // Process successful response
    try {
        // Decrypt the response data using the EUID-based key
        // response.data may be String, byte[], or InputStream depending on Hubitat version
        def rawData = response.data
        byte[] responseData
        if (rawData instanceof String) {
            // Convert base64 encoded string to byte array
            responseData = rawData.decodeBase64()
        } else if (rawData instanceof byte[]) {
            responseData = rawData
        } else if (rawData instanceof java.io.InputStream) {
            // Read InputStream to byte array (manual approach for Hubitat Groovy)
            ByteArrayOutputStream baos = new ByteArrayOutputStream()
            byte[] buffer = new byte[1024]
            int len
            while ((len = rawData.read(buffer)) != -1) {
                baos.write(buffer, 0, len)
            }
            responseData = baos.toByteArray()
        } else {
            throw new Exception("Unexpected response data type: ${rawData?.class?.name}")
        }
        String decryptedData = decryptPayload(responseData, state.euidToken)
        
        // Parse the decrypted JSON response
        def parsedData = new JsonSlurper().parseText(decryptedData)
        
        // Log the response structure for debugging (first time or on error)
        if (isDebugEnabled()) {
            log.debug "Gateway response structure: ${parsedData?.keySet()?.join(', ') ?: 'empty'}"
        }
        
        // Validate response structure
        if (!parsedData || !(parsedData instanceof Map)) {
            throw new Exception("Invalid response structure: not a JSON object")
        }
        
        // Convert parsed data to the format expected by processGatewayData
        // Handle the actual gateway response format: { "id": [ {device1}, {device2}, ... ], "status": "success" }
        Map<String, Object> climateData = [:]
        Map<String, Object> switchData = [:]
        
        // Parse devices from the 'id' array (actual gateway response format)
        if (parsedData.id && parsedData.id instanceof List) {
            log.debug "Found ${parsedData.id.size()} device objects in gateway response"
            parsedData.id.each { deviceObj ->
                if (!(deviceObj instanceof Map)) return
                
                def data = deviceObj.data
                def deviceL = deviceObj.DeviceL
                def zdo = deviceObj.sZDO
                def it600th = deviceObj.sIT600TH
                def it600wc = deviceObj.sIT600WC
                def sEndpt = deviceObj.sEndpt
                
                if (!data || !data.UniID) return
                
                def uniID = data.UniID.toLowerCase()
                def deviceType = data.DeviceType as Integer
                def deviceSubType = data.DeviceSubType as Integer
                
                // Get device name from ZDO
                def deviceName = "Unknown"
                if (zdo && zdo.DeviceName) {
                    try {
                        def nameJson = new JsonSlurper().parseText(zdo.DeviceName)
                        deviceName = nameJson.deviceName ?: "Unknown"
                    } catch (e) {
                        deviceName = zdo.DeviceName
                    }
                }
                
                // Get model from DeviceL
                def model = deviceL?.ModelIdentifier_i ?: "Unknown"
                
                // Determine device type and extract relevant data
                if (deviceType == 100 && deviceSubType == 12) {
                    // AWRT10RF Thermostat (DeviceSubType 12)
                    def thermostatData = [
                        id: uniID,
                        name: deviceName,
                        model: model,
                        type: "thermostat",
                        currentTemperature: it600th?.LocalTemperature_x100 ? (it600th.LocalTemperature_x100 / 100.0) : null,
                        targetTemperature: it600th?.HeatingSetpoint_x100 ? (it600th.HeatingSetpoint_x100 / 100.0) : null,
                        presetMode: it600th?.HoldType != null ? [
                            0: "follow_schedule",
                            1: "permanent_hold", 
                            2: "temporary_hold",
                            3: "standby",
                            4: "away"
                        ].get(it600th.HoldType, "follow_schedule") : "follow_schedule",
                        hvacMode: it600th?.SystemMode != null ? [
                            0: "off",
                            4: "heat"
                        ].get(it600th.SystemMode, "off") : "off",
                        hvacAction: it600th?.HeatingControl != null ? [
                            0: "off",
                            1: "heating"
                        ].get(it600th.HeatingControl, "off") : "off",
                        isLocked: it600th?.LockKey != null ? (it600th.LockKey == 1) : false
                    ]
                    climateData[uniID] = thermostatData
                } else if (deviceType == 100 && deviceSubType == 128) {
                    // IT600PumpWC - Wireless Pump Relay Control (switch)
                    def switchDeviceData = [
                        id: uniID,
                        name: deviceName,
                        model: model,
                        type: "switch",
                        state: "unknown"  // Pump relay state not directly in response
                    ]
                    switchData[uniID] = switchDeviceData
                }
                // Skip coordinator (DeviceType 200) and gateway (DeviceType 300)
            }
        }
        // Also support legacy format with climate/switch maps for backwards compatibility
        else if (parsedData.climate) {
            if (parsedData.climate instanceof Map) {
                climateData = parsedData.climate
            } else if (parsedData.climate instanceof List) {
                parsedData.climate.eachWithIndex { item, idx ->
                    if (item instanceof Map && item.id) {
                        climateData[item.id] = item
                    } else if (item instanceof Map) {
                        climateData["climate_${idx}"] = item
                    }
                }
            }
        }
        
        if (parsedData.switch) {
            if (parsedData.switch instanceof Map) {
                switchData = parsedData.switch
            } else if (parsedData.switch instanceof List) {
                parsedData.switch.eachWithIndex { item, idx ->
                    if (item instanceof Map && item.id) {
                        switchData[item.id] = item
                    } else if (item instanceof Map) {
                        switchData["switch_${idx}"] = item
                    }
                }
            }
        }
        
        Map<String, Object> gatewayData = [
            climate: climateData,
            switch: switchData
        ]
        
        processGatewayData(gatewayData)
        setGatewayStatus("connected")
        // Reset consecutive failure count on success
        state.consecutiveFailures = 0
        
    } catch (Exception e) {
        log.error "Error processing gateway response: ${e.message}"
        log.debug "Response data (first 200 chars): ${response.data?.encodeBase64()?.getAt(0..200) ?: 'empty'}"
        setGatewayStatus("data_error")
        scheduleRetryPoll()
    }
}

/**
 * Schedule a retry poll with exponential backoff and circuit breaker
 */
void scheduleRetryPoll() {
    state.failedConnectionAttempts = (state.failedConnectionAttempts ?: 0) + 1
    int maxFailures = 5
    
    if (state.failedConnectionAttempts <= maxFailures) {
        // Exponential backoff: 30s, 60s, 120s, 240s, 480s
        int delaySeconds = 30 * (2 ** (state.failedConnectionAttempts - 1))
        delaySeconds = Math.min(delaySeconds, 480) // Cap at 8 minutes
        log.info "Scheduling retry connection to Salus Gateway in ${delaySeconds}s (attempt ${state.failedConnectionAttempts}/${maxFailures})"
        runIn(delaySeconds, "pollGatewayStatus")
    } else {
        log.error "Max consecutive failed connection attempts (${maxFailures}) reached - enabling circuit breaker"
        setGatewayStatus("gateway_unreachable")
        // Schedule circuit breaker recovery after 1 hour
        if (!state.circuitBreakerScheduled) {
            state.circuitBreakerScheduled = true
            runIn(3600, "resetCircuitBreaker")
            log.info "Circuit breaker activated - will attempt recovery in 1 hour"
        }
    }
}

/**
 * Reset circuit breaker and resume polling
 */
void resetCircuitBreaker() {
    log.info "Circuit breaker recovery - attempting to reconnect to gateway"
    state.circuitBreakerScheduled = false
    state.failedConnectionAttempts = 0
    if (isConfigured()) {
        connectToGateway()
    }
}

Boolean connectToGateway() {
    if (!isConfigured()) {
        setGatewayStatus("not configured")
        return false
    }
    
    setGatewayStatus("connecting")
    try {
        pollGatewayStatus()
        setGatewayStatus("connected")
        return true
    } catch (e) {
        log.error "Connection failed: ${e}"
        setGatewayStatus("failed")
        return false
    }
}

void disconnectFromGateway() {
    setGatewayStatus("disconnected")
}

void setGatewayStatus(String status) {
    state.gatewayStatus = status
    state.lastUpdate = status == "connected" ? new Date().format("yyyy-MM-dd HH:mm:ss") : null
}


/**
 * Schedule periodic status polling based on configured interval
 */
void scheduleStatusPolling() {
    // Unschedule any existing polling
    unschedule("pollGatewayStatus")
    
    // Use pollInterval from settings, default to POLL_INTERVAL_MINUTES
    int interval = settings?.pollInterval ?: POLL_INTERVAL_MINUTES
    
    // Schedule periodic polling using runEveryXMinutes
    // For intervals not directly supported by runEveryXMinutes, use cron
    if (interval <= 60) {
        // Use runEveryXMinutes for intervals up to 60 minutes
        if (interval == 1) {
            runEvery1Minute("pollGatewayStatus")
        } else if (interval == 2) {
            runEvery2Minutes("pollGatewayStatus")
        } else if (interval == 5) {
            runEvery5Minutes("pollGatewayStatus")
        } else if (interval == 10) {
            runEvery10Minutes("pollGatewayStatus")
        } else if (interval == 15) {
            runEvery15Minutes("pollGatewayStatus")
        } else if (interval == 30) {
            runEvery30Minutes("pollGatewayStatus")
        } else {
            // For other intervals, use cron expression
            String cronExpression = "0 */${interval} * * *"
            schedule(cronExpression, "pollGatewayStatus")
        }
        log.debug "Scheduled status polling every ${interval} minutes"
    } else {
        // For intervals > 60 minutes, use cron
        String cronExpression = "0 0 */${interval} * * *"
        schedule(cronExpression, "pollGatewayStatus")
        log.debug "Scheduled status polling every ${interval} minutes (via cron)"
    }
}

/**
 * Poll gateway for status data
 * This method calls fetchGatewayData() which performs async HTTP request
 */
void pollGatewayStatus() {
    log.debug "Polling gateway for status"
    if (!isConfigured()) {
        log.warn "Cannot poll gateway: not configured"
        return
    }
    
    fetchGatewayData()
}




/**
 * Test basic IP connectivity to the Salus Gateway
 * Performs HTTP GET to check if gateway is reachable
 * @param gatewayIP The gateway IP address or hostname
 * @return void (async - result via callback)
 */
void testIpConnectivity(String gatewayIP) {
    // Initiate async HTTP GET to gateway root
    // Use try-catch because httpGet may throw exception for 404
    try {
        def params = [
            uri: "http://${gatewayIP}:80/",
            timeout: 5
        ]
        httpGet(params) { response ->
            ipConnectivityResponseHandler(response)
        }
    } catch (e) {
        // Handle exception (e.g., 404 throws ExecutorHttpResponseException)
        log.debug "httpGet threw exception: ${e.message}"
        // Analyze exception to determine failure layer
        def errorMsg = e.message.toLowerCase()
        def layer = "unknown"
        def detail = e.message
        
        if (errorMsg.contains("unknownhost") || errorMsg.contains("dns") || errorMsg.contains("nameresolution")) {
            layer = "layer3_dns"
            detail = "DNS resolution failed for '${gatewayIP}'. Please check the gateway hostname/IP address in settings."
        } else if (errorMsg.contains("connection refused") || errorMsg.contains("connectexception") || errorMsg.contains("connectionreset")) {
            layer = "layer4_tcp"
            detail = "TCP connection to port 80 refused or reset. Please verify the gateway IP address is correct and gateway is powered on."
        } else if (errorMsg.contains("timeout") || errorMsg.contains("timed out")) {
            layer = "layer4_tcp"
            detail = "TCP connection to port 80 timed out (5s). Please check the gateway IP address and network connectivity."
        } else if (errorMsg.contains("404") || errorMsg.contains("not found")) {
            // 404 is actually success - gateway is reachable
            layer = "layer7_http"
            detail = "HTTP 404 - gateway reachable"
        } else if (errorMsg.contains("500") || errorMsg.contains("502") || errorMsg.contains("503") || errorMsg.contains("504")) {
            layer = "layer7_http"
            detail = "HTTP server error: ${e.message}. Gateway is reachable but returned server error."
        }
        
        log.info "Connectivity test: ${detail} [${layer}]"
        
        // Create a mock response with status based on layer
        int mockStatus
        boolean success
        if (layer == "layer3_dns" || layer == "layer4_tcp") {
            mockStatus = -1
            success = false
        } else if (layer == "layer7_http" && detail.contains("404")) {
            mockStatus = 404
            success = true
        } else {
            mockStatus = 0
            success = false
        }
        
        def mockResponse = [status: mockStatus, data: null, errorMessage: detail, failureLayer: layer]
        ipConnectivityResponseHandler(mockResponse)
    }
}

/**
 * Handle IP connectivity test response
 */
void ipConnectivityResponseHandler(response) {
    log.debug "ipConnectivityResponseHandler called with status: ${response.status}"
    Map result
    if (response.status < 0) {
        // Network/TCP layer failure
        def layer = response.failureLayer ?: "layer4_tcp"
        def detail = response.errorMessage ?: "Network error (connection refused, timeout, or DNS)"
        result = [success: false, message: detail, failureLayer: layer]
    } else if (response.status >= 200 && response.status < 500) {
        // Any HTTP response (2xx, 3xx, 4xx) means gateway is reachable at network level
        // 404 is expected since gateway root endpoint doesn't exist
        result = [success: true, message: "Gateway reachable", failureLayer: "none"]
    } else {
        result = [success: false, message: "Gateway returned HTTP ${response.status}", failureLayer: "layer7_http"]
    }
    
    log.debug "IP test result: ${result}"
    state.testConnectionResult = result
    // Schedule a page refresh to show results
    runIn(1, "refreshPage")
    
    // If IP test passed and we have EUID, auto-run EUID test
    if (result.success && settings.euidToken) {
        log.info "IP test passed, auto-running EUID test..."
        testEuidCommunication(settings.gatewayIP, settings.euidToken)
    }
}

/**
 * Test EUID/logical communication with the Salus Gateway
 * Performs encrypted request/response cycle
 * @param gatewayIP The gateway IP address
 * @param euidToken The EUID token for encryption
 * @return void (async - result via callback)
 */
void testEuidCommunication(String gatewayIP, String euidToken) {
    // First validate EUID format
    def euidPattern = /^[0-9A-Fa-f]{16}$/
    if (!euidToken?.matches(euidPattern)) {
        state.euidTestResult = [success: false, message: "Invalid EUID format (expected 16 hex characters)"]
        updated()
        return
    }
    
    // Send encrypted readall request
    String requestBody = '{"requestAttr": "readall"}'
    byte[] encrypted = encryptPayload(requestBody, euidToken)
    log.debug "EUID test: requestBody=$requestBody"
    log.debug "EUID test: encrypted length=${encrypted.length}, first 50 bytes (hex): ${encrypted[0..Math.min(49, encrypted.length-1)].collect { String.format('%02x', it) }.join(' ')}"
    
    log.debug "EUID test: About to create params and call httpPost"
    
    // Use async HTTP POST with callback
    log.debug "EUID test: Sending httpPost to ${gatewayIP}"
    def params = [
        uri: "http://${gatewayIP}:80/deviceid/read",
        contentType: "text/css",
        body: encrypted,
        headers: ["content-type":"application/json"],
        timeout: state.httpTimeout,
        textParser: false
    ]
    log.debug "httpPost params: ${params}"
    try {
        log.debug "EUID test: Calling httpPost..."
        httpPost(params) { response ->
            log.debug "httpPost callback invoked with response status: ${response?.status}"
            euidTestResponseHandler(response)
        }
        log.debug "httpPost call completed (async)"
    } catch (Exception e) {
        log.error "httpPost call threw exception: ${e.message}"
        e.printStackTrace()
        throw e
    }
}

/**
 * Handle EUID test response
 */
void euidTestResponseHandler(response) {
    log.debug "EUID test callback invoked with status: ${response.status}"
    Map result
    log.debug "EUID test response status: ${response.status}, data type: ${response.data?.class?.name}, data length: ${response.data instanceof byte[] ? response.data.length : (response.data instanceof String ? response.data.length() : 'InputStream')}"
    if (response.data instanceof String) {
        log.debug "Response data (String, first 200 chars): ${response.data.substring(0, Math.min(200, response.data.length()))}"
    } else if (response.data instanceof byte[]) {
        log.debug "Response data (byte[], first 100 bytes hex): ${response.data[0..Math.min(99, response.data.length-1)].collect { String.format('%02x', it) }.join(' ')}"
    } else if (response.data instanceof java.io.InputStream) {
        log.debug "Response data is InputStream, reading to byte array"
    }
    if (response.status < 0) {
        // Network/TCP layer failure
        def layer = "layer4_tcp"
        def detail = response.errorMessage ?: "Network error (connection refused, timeout, or DNS)"
        result = [success: false, message: detail, failureLayer: layer]
    } else if (response.status == 200) {
        try {
            log.debug "EUID test: Starting decryption process"
            // Decrypt the response data using the EUID-based key (same as handleGatewayResponse)
            // response.data may be String, byte[], or InputStream depending on Hubitat version
            def rawData = response.data
            byte[] responseData
            if (rawData instanceof String) {
                // Convert base64 encoded string to byte array
                responseData = rawData.decodeBase64()
            } else if (rawData instanceof byte[]) {
                responseData = rawData
            } else if (rawData instanceof java.io.InputStream) {
                // Read InputStream to byte array (manual approach for Hubitat Groovy)
                log.debug "Converting InputStream to byte array"
                ByteArrayOutputStream baos = new ByteArrayOutputStream()
                byte[] buffer = new byte[1024]
                int len
                while ((len = rawData.read(buffer)) != -1) {
                    baos.write(buffer, 0, len)
                }
                responseData = baos.toByteArray()
                log.debug "Converted to byte array, length: ${responseData.length}"
                // Log first 32 bytes as hex to determine if base64 or raw binary
                log.debug "First 32 bytes (hex): ${responseData[0..Math.min(31, responseData.length-1)].collect { String.format('%02x', it) }.join(' ')}"
                // Also try to interpret as string
                try {
                    String asString = new String(responseData, "UTF-8")
                    log.debug "First 200 chars as UTF-8: ${asString.substring(0, Math.min(200, asString.length()))}"
                } catch (e) {
                    log.debug "Response is not valid UTF-8"
                }
            } else {
                throw new Exception("Unexpected response data type: ${rawData?.class?.name}")
            }
            String decryptedData = decryptPayload(responseData, state.euidToken)
            log.debug "Decrypted data length: ${decryptedData?.length()}, first 200 chars: ${decryptedData?.substring(0, Math.min(200, decryptedData.length()))}"

            // Parse the decrypted JSON response
            def parsedData = new JsonSlurper().parseText(decryptedData)
            
            // Validate response structure
            if (!parsedData || !(parsedData instanceof Map)) {
                throw new Exception("Invalid response structure: not a JSON object")
            }
            
            log.debug "Gateway response structure: ${parsedData?.keySet()?.join(', ') ?: 'empty'}"
            
            result = [success: true, message: "EUID test successful - encrypted communication working", failureLayer: "none"]
        } catch (Exception e) {
            // Decryption failure - likely incorrect EUID or encryption mismatch
            def layer = "layer7_crypto"
            def detail = "EUID test failed - decryption/parsing error: ${e.message}. Please verify the EUID is correct (16 hex characters from gateway label)."
            log.error "Decryption error: ${e.message}"
            e.printStackTrace()
            result = [success: false, message: detail, failureLayer: layer]
        }
    } else if (response.status >= 400 && response.status < 500) {
        // HTTP 4xx - gateway reachable but client error (wrong path, auth, etc)
        def layer = "layer7_http"
        def detail = "HTTP ${response.status}: Gateway reachable but returned client error"
        result = [success: false, message: detail, failureLayer: layer]
    } else if (response.status >= 500 && response.status < 600) {
        // HTTP 5xx - gateway reachable but server error
        def layer = "layer7_http"
        def detail = "HTTP ${response.status}: Gateway reachable but returned server error"
        result = [success: false, message: detail, failureLayer: layer]
    } else {
        result = [success: false, message: "Gateway returned HTTP ${response.status}", failureLayer: "unknown"]
    }
    
    state.euidTestResult = result
    // Schedule a page refresh to show results
    runIn(1, "refreshPage")
}

/**
 * Refresh the app page after async operations
 * This triggers a page reload to display updated test results
 */
void refreshPage() {
    // No-op - state changes will be reflected on next page load
    log.debug "Page refresh scheduled after async test"
}

void processGatewayData(Map<String, Object> gatewayData) {
    if (!gatewayData) return
    
    if (gatewayData.climate) {
        gatewayData.climate.each { id, data ->
            if (state.deviceMap?.containsKey(id)) {
                updateClimateChildDevice(id, data)
                sendEventToChild(id, data, "climate")
            } else {
                createClimateChildDevice(id, data)
            }
        }
    }
    
    if (gatewayData.switch) {
        gatewayData.switch.each { id, data ->
            if (state.deviceMap?.containsKey(id)) {
                updateSwitchChildDevice(id, data)
                sendEventToChild(id, data, "switch")
            } else {
                createSwitchChildDevice(id, data)
            }
        }
    }
    
    cleanupRemovedDevices(gatewayData)
}

/**
 * Send state update event to child app
 */
void sendEventToChild(String deviceId, Map<String, Object> data, String deviceType) {
    def deviceInfo = getDeviceInfo(deviceId)
    if (deviceInfo && deviceInfo.childAppId) {
        def child = getChildApp(deviceInfo.childAppId)
        if (child) {
            Map<String, Object> eventData = [gatewayStatus: "connected", lastUpdate: new Date().format("yyyy-MM-dd HH:mm:ss")]
            eventData.putAll(data)
            child.sendEvent(name: "gatewayUpdate", value: "update", data: eventData)
        }
    }
}

void createClimateChildDevice(String deviceId, Map<String, Object> data) {
    String childId = createChildApp("SalusThermostatController",
        [label: "${data.name ?: 'Thermostat'} Thermostat", installOnOpen: true])
    if (childId) {
        setDeviceInfo(deviceId, childId, null)
        configureClimateChildDevice(childId, deviceId, data)
    }
}

void createSwitchChildDevice(String deviceId, Map<String, Object> data) {
    String childId = createChildApp("SalusSwitchController",
        [label: "${data.name ?: 'Switch'} Switch", installOnOpen: true])
    if (childId) {
        setDeviceInfo(deviceId, childId, null)
        configureSwitchChildDevice(childId, deviceId, data)
    }
}

void configureClimateChildDevice(String appId, String deviceId, Map<String, Object> data) {
    def child = getChildApp(appId)
    if (child) {
        // Pass configuration via settings (must be defined in child app preferences)
        child.updateSetting("deviceId", deviceId)
        child.updateSetting("deviceName", data.name ?: "Thermostat")
        child.updateSetting("deviceModel", data.model ?: "Unknown")
        child.updateSetting("parentAppId", this.app.id)
        child.updateSetting("temperatureUnit", getTemperatureUnit())
        initializeClimateState(appId, data)
    }
}

void configureSwitchChildDevice(String appId, String deviceId, Map<String, Object> data) {
    def child = getChildApp(appId)
    if (child) {
        child.updateSetting("deviceId", deviceId)
        child.updateSetting("deviceName", data.name ?: "Switch")
        child.updateSetting("deviceModel", data.model ?: "Unknown")
        child.updateSetting("parentAppId", this.app.id)
        child.updateSetting("temperatureUnit", getTemperatureUnit())
        initializeSwitchState(appId, data)
    }
}

void initializeClimateState(String appId, Map<String, Object> data) {
    def child = getChildApp(appId)
    double tempC = data.currentTemperature ?: 0
    double setpointC = data.targetTemperature ?: 0
    String tempUnit = getTemperatureUnit()
    
    child.setDeviceState(
        temperature: tempC,
        temperatureF: convertToPreferredUnit(tempC, tempUnit),
        heatingSetpoint: setpointC,
        heatingSetpointF: convertToPreferredUnit(setpointC, tempUnit),
        presetMode: data.presetMode ?: "follow_schedule",
        thermostatMode: data.hvacMode ?: "heat",
        hvacAction: data.hvacAction ?: "idle",
        isLocked: data.isLocked ?: false
    )
}

void initializeSwitchState(String appId, Map<String, Object> data) {
    def child = getChildApp(appId)
    child.setDeviceState(
        switch: data.state ?: "off",
        switchName: data.name ?: "",
        switchModel: data.model ?: ""
    )
}

void updateClimateChildDevice(String deviceId, Map<String, Object> data) {
    def deviceInfo = getDeviceInfo(deviceId)
    if (deviceInfo && deviceInfo.virtualDni) {
        def child = getChildDevice(deviceInfo.virtualDni)
        if (child) {
            String tempUnit = getTemperatureUnit()
            double tempC = data.currentTemperature ?: 0
            double setpointC = data.targetTemperature ?: 0
            child.updateState(
                temperature: tempC,
                heatingSetpoint: setpointC,
                presetMode: data.presetMode,
                thermostatMode: data.hvacMode,
                hvacAction: data.hvacAction,
                isLocked: data.isLocked
            )
        }
    } else if (deviceInfo && deviceInfo.childAppId) {
        // Fallback: try via child app
        String appId = deviceInfo.childAppId
        initializeClimateState(appId, data)
    }
}

void updateSwitchChildDevice(String deviceId, Map<String, Object> data) {
    def deviceInfo = getDeviceInfo(deviceId)
    if (deviceInfo && deviceInfo.virtualDni) {
        def child = getChildDevice(deviceInfo.virtualDni)
        if (child) {
            child.updateState(switch: data.state ?: "off")
        }
    } else if (deviceInfo && deviceInfo.childAppId) {
        String appId = deviceInfo.childAppId
        getChildApp(appId)?.setDeviceState(switch: data.state ?: "off")
    }
}

void cleanupRemovedDevices(Map<String, Object> data) {
    Set ids = new HashSet()
    ids.addAll(data.climate?.keySet() ?: [])
    ids.addAll(data.switch?.keySet() ?: [])
    
    state.deviceMap?.findAll { id, _ -> !ids.contains(id) }?.each { id, info ->
        try { 
            if (info?.childAppId) deleteChildApp(info.childAppId)
            if (info?.virtualDni) deleteChildDevice(info.virtualDni)
            removeDeviceInfo(id)
        }
        catch (e) { log.error "Error removing ${id}: ${e}" }
    }
}

/**
 * Called by child app to register its virtual device DNI
 */
void updateVirtualDni(String deviceId, String virtualDni) {
    def deviceInfo = getDeviceInfo(deviceId)
    if (deviceInfo) {
        deviceInfo.virtualDni = virtualDni
        log.debug "Updated virtual DNI for ${deviceId}: ${virtualDni}"
    } else {
        log.warn "updateVirtualDni called for unknown deviceId: ${deviceId}"
    }
}

/**
 * Get device info from deviceMap with safe access
 * @param deviceId The device ID
 * @return Map with childAppId and virtualDni, or null if not found
 */
Map getDeviceInfo(String deviceId) {
    return state.deviceMap?.get(deviceId)
}

/**
 * Set device info in deviceMap
 * @param deviceId The device ID
 * @param childAppId The child app ID
 * @param virtualDni The virtual device DNI (optional)
 */
void setDeviceInfo(String deviceId, String childAppId, String virtualDni = null) {
    state.deviceMap = state.deviceMap ?: [:]
    state.deviceMap[deviceId] = [childAppId: childAppId, virtualDni: virtualDni]
}

/**
 * Remove device info from deviceMap
 * @param deviceId The device ID
 */
void removeDeviceInfo(String deviceId) {
    state.deviceMap?.remove(deviceId)
}

def sendCommandToGateway(String deviceId, String command, Object params) {
    if (!isConfigured()) return [success:false, error:"Not configured"]
    
    try {
        Boolean result = executeGatewayCommand(deviceId, command, params)
        return result ? [success:true] : [success:false, error:"Failed"]
    } catch (e) {
        return [success:false, error:"${e}"]
    }
}

Boolean executeGatewayCommand(String deviceId, String command, Object params) {
    return executeGatewayCommandWithRetry(deviceId, command, params, 0)
}

Boolean executeGatewayCommandWithRetry(String deviceId, String command, Object params, Integer retryCount) {
    String euid = state.euidToken
    String host = state.gatewayIP
    
    String requestBody
    switch (command) {
        case "setTemperature":
        case "setHeatingSetpoint":
            // Convert from user's preferred unit to Celsius
            double tempC = convertFromPreferredUnit(params instanceof Map ? params.value : params, getTemperatureUnit())
            int tempX100 = Math.round(tempC * 100)
            requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sIT600TH\":{\"SetHeatingSetpoint_x100\":${tempX100}}}]}"
            break
            
        case "setPresetMode":
            def preset = (params instanceof Map ? params.value : params)?.toString()?.toLowerCase()
            def holdType = [follow_schedule:"STANDBY", permanent_hold:"PERMANENT_HOLD", 
                           standby:"OFF", away:"AWAY"].get(preset, "STANDBY")
            requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sIT600TH\":{\"SetHoldType\":${holdType}}}]}"
            break
            
        case "setThermostatLock":
            def locked = params instanceof Map ? params.value : params
            requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sTherUIS\":{\"SetLockKey\":${locked ? 1 : 0}}}]}"
            break
            
        case "turnOnSwitch":
            requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sOnOffS\":{\"SetOnOff\":1}}]}"
            break
            
        case "turnOffSwitch":
            requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sOnOffS\":{\"SetOnOff\":0}}]}"
            break
            
        default:
            log.warn "Unsupported command: ${command}"
            return false
    }
    
    if (!requestBody) return false
    
    try {
        byte[] encrypted = encryptPayload(requestBody, euid)
        def httpParams = [
            uri: "http://${host}:80/deviceid/write",
            contentType: "application/json",
            body: encrypted,
            headers: ["content-type":"application/json"],
            timeout: state.httpTimeout
        ]
        httpPost(httpParams) { response ->
            commandResponseHandler(response)
        }
        return true
    } catch (e) {
        log.error "Command failed (attempt ${retryCount + 1}): ${e}"
        
        // Retry with exponential backoff if we haven't exceeded max retries
        if (retryCount < MAX_COMMAND_RETRIES) {
            Integer delay = COMMAND_RETRY_DELAYS[retryCount]
            log.info "Scheduling command retry ${retryCount + 1}/${MAX_COMMAND_RETRIES} in ${delay} seconds"
            runIn(delay, {
                executeGatewayCommandWithRetry(deviceId, command, params, retryCount + 1)
            })
            return true  // Return true to indicate command was queued for retry
        } else {
            log.error "Command failed after ${MAX_COMMAND_RETRIES} retries"
            return false
        }
    }
}

def commandResponseHandler(response) {
    log.debug "Command response status: ${response.status}"
    
    if (response.status < 0) {
        log.error "Command network error: ${response.errorMessage ?: 'Unknown network error'}"
        setGatewayStatus("command_network_error")
        return
    }
    
    if (response.status != 200) {
        log.warn "Command HTTP error: ${response.status}"
        setGatewayStatus("command_http_error_${response.status}")
        return
    }
    
    // Command sent successfully - try to decrypt response to confirm it was processed
    try {
        byte[] responseData = response.data
        if (responseData instanceof String) {
            responseData = responseData.decodeBase64()
        }
        String decryptedData = decryptPayload(responseData, state.euidToken)
        def parsedData = new JsonSlurper().parseText(decryptedData)
        
        // Check if response indicates success
        if (parsedData && parsedData instanceof Map) {
            // Look for success indicators in response
            def result = parsedData.result
            if (result) {
                log.debug "Command confirmed by gateway: ${result}"
                setGatewayStatus("command_confirmed")
            } else {
                log.debug "Command sent successfully - awaiting next poll for state confirmation"
                setGatewayStatus("command_sent")
            }
        } else {
            log.debug "Command sent successfully - awaiting next poll for state confirmation"
            setGatewayStatus("command_sent")
        }
    } catch (Exception e) {
        log.debug "Could not parse command confirmation response (this is normal): ${e.message}"
        setGatewayStatus("command_sent")
    }
}

void retryConnection() {
    state.retryCount = state.retryCount ?: 0
    if (state.retryCount < 3) {
        state.retryCount++
        runIn(state.retryCount * 10, "attemptReconnection")
    } else {
        setGatewayStatus("failed")
        state.retryCount = 0
    }
}

void attemptReconnection() {
    if (connectToGateway()) {
        state.retryCount = 0
        scheduleStatusPolling()
    } else {
        retryConnection()
    }
}
