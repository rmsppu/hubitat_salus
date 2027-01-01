/* Id: df0bdb1 */
/* Date: 2026-12-31 21:46:53 */

/**
 * GatewayCommunicator.groovy - Core Salus Gateway Communication Logic
 * 
 * Extracts the communication logic from SalusGatewayConnector.groovy into a
 * reusable class that uses the HubitatShim for standalone execution.
 * 
 * This class accepts encryption functions as constructor parameters to use
 * SalusCommon.groovy by reference without copying its code.
 */

// =============================================================================
// Version Numbers - Maintained manually or by release script
// =============================================================================
// COMPONENT_VERSION: Increment when THIS FILE changes (per-source-code version)
// PACKAGE_VERSION: Increment on ANY git push (overall release version)
@Field static final String GATEWAYCOMM_COMPONENT_NAME = "Gateway_Communicator library"
@Field static final String GATEWAYCOMM_COMPONENT_VERSION = "0.1.6"
@Field static final String GATEWAYCOMM_PACKAGE_VERSION = "0.1.10"
@Field static final String GATEWAYCOMM_BUILD_VERSION = "Gateway_Communicator library version ${GATEWAYCOMM_COMPONENT_VERSION} (package ${GATEWAYCOMM_PACKAGE_VERSION})"

// For hubitat-deploy version parsing
def appVersion() { return "0.1.6" }

import groovy.json.JsonSlurper
import groovy.transform.Field

class GatewayCommunicator {
    final HubitatShim shim
    final Closure encryptPayloadFn
    final Closure decryptPayloadFn
    final Closure convertFromPreferredUnitFn
    
    GatewayCommunicator(HubitatShim shim, Closure encryptPayloadFn, Closure decryptPayloadFn, Closure convertFromPreferredUnitFn) {
        this.shim = shim
        this.encryptPayloadFn = encryptPayloadFn
        this.decryptPayloadFn = decryptPayloadFn
        this.convertFromPreferredUnitFn = convertFromPreferredUnitFn
    }
    
    // ---- Public API for CLI commands ----
    
    /**
     * Test basic IP connectivity to the Salus Gateway
     * Performs HTTP GET to check if gateway is reachable
     * @return Map with success status and message
     */
    Map testIpConnectivity() {
        shim.log.info "Testing IP connectivity to ${shim.gatewayIP}"
        
        def response = shim.httpGet(
            [uri: shim.gatewayIP, port: 80, path: "/", timeout: 5],
            "ipConnectivityResponseHandler"
        )
        
        return response
    }
    
    void ipConnectivityResponseHandler(Map response) {
        if (response.status < 0) {
            throw new RuntimeException("Network error: ${response.errorMessage}")
        }
        // Any HTTP response (even 404) means the gateway is reachable at network level
        shim.log.info "Gateway reachable at ${shim.gatewayIP} (HTTP ${response.status})"
    }
    
    /**
     * Test EUID/logical communication with the Salus Gateway
     * Performs encrypted request/response cycle
     * @return Map with success status and message
     */
    Map testEuidCommunication() {
        shim.log.info "Testing EUID/logical communication with EUID: ${shim.euidToken}"
        
        // Validate EUID format
        def euidPattern = /^[0-9A-Fa-f]{16}$/
        if (!shim.euidToken?.matches(euidPattern)) {
            throw new RuntimeException("Invalid EUID format (expected 16 hex characters)")
        }
        
        // Send encrypted readall request
        String requestBody = '{"requestAttr": "readall"}'
        byte[] encrypted = encryptPayloadFn(requestBody, shim.euidToken)
        
        def response = shim.httpPost(
            [uri: shim.gatewayIP, port: 80, path: "/deviceid/read",
             contentType: "application/json", body: encrypted,
             headers: ["content-type":"application/json"], timeout: shim.httpTimeout],
            "euidTestResponseHandler"
        )
        
        return response
    }
    
    void euidTestResponseHandler(Map response) {
        if (response.status < 0) {
            throw new RuntimeException("Network error: ${response.errorMessage}")
        } else if (response.status == 200) {
            try {
                // Try to decrypt and parse response
                byte[] responseData = response.data
                if (responseData instanceof String) {
                    responseData = responseData.decodeBase64()
                }
                String decryptedData = decryptPayloadFn(responseData, shim.euidToken)
                def parsedData = new JsonSlurper().parseText(decryptedData)
                
                if (parsedData && parsedData instanceof Map) {
                    shim.log.info "EUID test successful - encrypted communication working"
                    // Store parsed data for later use
                    shim.state.gatewayData = parsedData
                } else {
                    throw new RuntimeException("Gateway responded but returned invalid data format")
                }
            } catch (Exception e) {
                throw new RuntimeException("EUID test failed - decryption/parsing error: ${e.message}")
            }
        } else {
            throw new RuntimeException("Gateway returned HTTP ${response.status}")
        }
    }
    
    /**
     * Fetch all devices from gateway (readall)
     * @return Map with status and parsed gateway data
     */
    Map fetchAllDevices() {
        shim.log.info "Fetching all devices from gateway"
        
        String requestBody = '{"requestAttr": "readall"}'
        byte[] encrypted = encryptPayloadFn(requestBody, shim.euidToken)
        
        def response = shim.httpPost(
            [uri: shim.gatewayIP, port: 80, path: "/deviceid/read",
             contentType: "application/json", body: encrypted,
             headers: ["content-type":"application/json"], timeout: shim.httpTimeout],
            "handleGatewayResponse"
        )
        
        return response
    }
    
    void handleGatewayResponse(Map response) {
        shim.log.debug "Response status: ${response.status}"
        
        // Handle HTTP-level errors
        if (response.status < 0) {
            throw new RuntimeException("Network error: ${response.errorMessage ?: 'Unknown network error'}")
        }
        
        if (response.status != 200) {
            throw new RuntimeException("Unexpected HTTP status: ${response.status}")
        }
        
        // Process successful response
        try {
            // Decrypt the response data using the EUID-based key
            byte[] responseData = response.data
            if (responseData instanceof String) {
                responseData = responseData.decodeBase64()
            }
            String decryptedData = decryptPayloadFn(responseData, shim.euidToken)
            
            // Parse the decrypted JSON response
            def parsedData = new JsonSlurper().parseText(decryptedData)
            
            // Log the FULL response for debugging
            if (shim.debugEnabled) {
                shim.log.debug "Full gateway response: $decryptedData"
            }
            
            // Log the response structure for debugging
            if (shim.debugEnabled) {
                shim.log.debug "Gateway response structure: ${parsedData?.keySet()?.join(', ') ?: 'empty'}"
            }
            
            // Validate response structure
            if (!parsedData || !(parsedData instanceof Map)) {
                throw new RuntimeException("Invalid response structure: not a JSON object")
            }
            
            // Convert parsed data to the format expected by processGatewayData
            // Response format: { "id": [ {device1}, {device2}, ... ], "status": "success" }
            Map<String, Object> climateData = [:]
            Map<String, Object> switchData = [:]
            
            // Parse devices from the 'id' array
            if (parsedData.id && parsedData.id instanceof List) {
                shim.log.debug "Found ${parsedData.id.size()} device objects in response"
                parsedData.id.each { deviceObj ->
                    if (!(deviceObj instanceof Map)) {
                        shim.log.debug "Skipping non-Map device object"
                        return
                    }
                    
                    def data = deviceObj.data
                    def deviceL = deviceObj.DeviceL
                    def zdo = deviceObj.sZDO
                    def it600th = deviceObj.sIT600TH
                    def it600wc = deviceObj.sIT600WC
                    def sEndpt = deviceObj.sEndpt
                    
                    shim.log.debug "Processing device: data=${data}, DeviceL=${deviceL}, zdo=${zdo}"
                    
                    if (!data || !data.UniID) {
                        shim.log.debug "Skipping device - no data or UniID"
                        return
                    }
                    
                    def uniID = data.UniID.toLowerCase()
                    def deviceType = data.DeviceType as Integer
                    def deviceSubType = data.DeviceSubType as Integer
                    
                    shim.log.debug "Device ${uniID}: DeviceType=${deviceType}, DeviceSubType=${deviceSubType}"
                    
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
                    
                    // Get model and device sub-type from DeviceL
                    def model = deviceL?.ModelIdentifier_i ?: "Unknown"
                    def deviceSubTypeFromL = deviceL?.DeviceSubType as Integer
                    
                    shim.log.debug "Device ${uniID}: DeviceSubType from DeviceL = ${deviceSubTypeFromL}"
                    
                    // Determine device type and extract relevant data
                    // Use DeviceSubType from DeviceL (not from data)
                    if (deviceType == 100 && deviceSubTypeFromL == 12) {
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
                    } else if (deviceType == 100 && deviceSubTypeFromL == 128) {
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
            
            Map<String, Object> gatewayData = [
                climate: climateData,
                switch: switchData
            ]
            
            // Store for CLI output
            shim.state.gatewayData = gatewayData
            shim.log.debug "Processed gateway data: ${climateData.size()} climate, ${switchData.size()} switch devices"
            
        } catch (Exception e) {
            throw new RuntimeException("Error processing gateway response: ${e.message}")
        }
    }
    
    /**
     * Send command to gateway (write)
     * @param deviceId The device UniID
     * @param command Command name (setTemp, setHeatingSetpoint, Off, On, setPresetMode, setThermostatLock)
     * @param params Map of parameters (value, etc.)
     * @return Map with status
     */
    Map sendCommand(String deviceId, String command, Map params) {
        shim.log.info "Sending command: $command to device: $deviceId with params: $params"
        
        String requestBody
        switch (command.toLowerCase()) {
            case "settemp":
            case "setheatingsetpoint":
                double tempC = convertFromPreferredUnitFn(params.value, shim.temperatureUnit)
                int tempX100 = Math.round(tempC * 100)
                requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sIT600TH\":{\"SetHeatingSetpoint_x100\":${tempX100}}}] }"
                break
                
            case "off":
            case "turnoff":
                requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sOnOffS\":{\"SetOnOff\":0}}]}"
                break
                
            case "on":
            case "turnon":
                requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sOnOffS\":{\"SetOnOff\":1}}]}"
                break
                
            case "setpresetmode":
            case "preset":
                def preset = params.value?.toString()?.toLowerCase()
                def holdType = [
                    follow_schedule: "STANDBY", 
                    permanent_hold: "PERMANENT_HOLD", 
                    standby: "OFF", 
                    away: "AWAY"
                ].get(preset, "STANDBY")
                requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sIT600TH\":{\"SetHoldType\":\"${holdType}\"}}]}"
                break
                
            case "setthermostatlock":
            case "lock":
                def locked = params.value ?: false
                requestBody = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${deviceId}\"},\"sTherUIS\":{\"SetLockKey\":${locked ? 1 : 0}}}] }"
                break
                
            default:
                throw new IllegalArgumentException("Unsupported command: $command")
        }
        
        if (!requestBody) {
            throw new RuntimeException("Failed to build request body for command: $command")
        }
        
        shim.log.debug "Request body: $requestBody"
        
        byte[] encrypted = encryptPayloadFn(requestBody, shim.euidToken)
        
        def response = shim.httpPost(
            [uri: shim.gatewayIP, port: 80, path: "/deviceid/write",
             contentType: "application/json", body: encrypted,
             headers: ["content-type":"application/json"], timeout: shim.httpTimeout],
            "commandResponseHandler"
        )
        
        return response
    }
    
    void commandResponseHandler(Map response) {
        shim.log.debug "Command response status: ${response.status}"
        
        if (response.status < 0) {
            throw new RuntimeException("Command network error: ${response.errorMessage ?: 'Unknown network error'}")
        }
        
        if (response.status != 200) {
            throw new RuntimeException("Command HTTP error: ${response.status}")
        }
        
        // Command sent successfully - try to decrypt response to confirm it was processed
        try {
            byte[] responseData = response.data
            if (responseData instanceof String) {
                responseData = responseData.decodeBase64()
            }
            String decryptedData = decryptPayloadFn(responseData, shim.euidToken)
            def parsedData = new JsonSlurper().parseText(decryptedData)
            
            if (parsedData && parsedData instanceof Map) {
                def result = parsedData.result
                if (result) {
                    shim.log.info "Command confirmed by gateway: ${result}"
                } else {
                    shim.log.info "Command sent successfully - awaiting next poll for state confirmation"
                }
            } else {
                shim.log.info "Command sent successfully - awaiting next poll for state confirmation"
            }
        } catch (Exception e) {
            shim.log.debug "Could not parse command confirmation response (this is normal): ${e.message}"
            shim.log.info "Command sent successfully"
        }
    }
    
    /**
     * Parse gateway data into a list of device maps for CLI output
     * @return List of device maps
     */
    List<Map> parseDeviceList() {
        def data = shim.state.gatewayData
        if (!data) return []
        
        List<Map> devices = []
        
        // Climate devices (thermostats)
        data.climate?.each { id, deviceData ->
            Map device = [
                id: id,
                name: deviceData.name ?: "Thermostat",
                model: deviceData.model ?: "Unknown",
                type: "thermostat",
                currentTemperature: deviceData.currentTemperature,
                targetTemperature: deviceData.targetTemperature,
                presetMode: deviceData.presetMode,
                hvacMode: deviceData.hvacMode,
                hvacAction: deviceData.hvacAction,
                isLocked: deviceData.isLocked
            ]
            devices << device
        }
        
        // Switch devices (relay zones)
        data.switch?.each { id, deviceData ->
            Map device = [
                id: id,
                name: deviceData.name ?: "Switch",
                model: deviceData.model ?: "Unknown",
                type: "switch",
                state: deviceData.state ?: "off"
            ]
            devices << device
        }
        
        return devices
    }
    
    /**
     * Find a device by name or ID
     * @param deviceNameOrId Device name or UniID
     * @return Device map or null if not found
     */
    Map findDevice(String deviceNameOrId) {
        def devices = parseDeviceList()
        return devices.find { it.id == deviceNameOrId || it.name == deviceNameOrId }
    }
}