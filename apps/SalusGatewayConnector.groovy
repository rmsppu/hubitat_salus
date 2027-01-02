/**
 * Salus Gateway Connector - Parent Application
 * Connects to Salus Universal Gateway and manages child devices
 */

 /* Id: a5c93df */
 /* Date: 2026-12-31 14:35:09 */

import groovy.json.JsonSlurper
import groovy.transform.Field
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.IvParameterSpec

// Device Models
@Field static final String MODEL_AWRT10RF = "AWRT10RF"
@Field static final String MODEL_AS20WRF = "AS20WRF"
@Field static final String MODEL_AKL04P = "AKL04P"

// Device Types
@Field static final String DEVICE_TYPE_THERMOSTAT = "climate"
@Field static final String DEVICE_TYPE_SWITCH = "switch"

// Thermostat Constants
@Field static final List<String> THERMOSTAT_PRESETS = ["follow_schedule","permanent_hold","temporary_hold","standby","away"]
@Field static final List<String> THERMOSTAT_MODES = ["off","heat"]
@Field static final List<String> THERMOSTAT_FAN_MODES = ["auto"]

// AES-256-CBC Encryption (fixed IV, MD5-derived key from "Salus-{euid}", PKCS7)
@Field static final byte[] IV = [0x88,0xA6,0xB0,0x79,0x5D,0x85,0xDB,0xFC,0xE6,0xE0,0xB3,0xE9,0xA6,0x29,0x65,0x4B] as byte[]

byte[] generateEncryptionKey(String euid) {
    MessageDigest md = MessageDigest.getInstance("MD5")
    byte[] keyMaterial = md.digest("Salus-${euid.toLowerCase()}".getBytes())
    byte[] key = new byte[32]
    for (int i = 0; i < 16; i++) {
        key[i] = keyMaterial[i]
    }
    return key
}

byte[] generateEncryptionKey128(String euid) {
    MessageDigest md = MessageDigest.getInstance("MD5")
    return md.digest("Salus-${euid.toLowerCase()}".getBytes())
}

byte[] encryptPayload(String jsonPayload, String euid) {
    byte[] key = generateEncryptionKey(euid)
    Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(IV))
    return cipher.doFinal(jsonPayload.getBytes("UTF-8"))
}

String decryptPayload(byte[] ciphertext, String euid) {
    try {
        byte[] key = generateEncryptionKey(euid)
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(IV))
        int remainder = ciphertext.length % 16
        if (remainder > 0) ciphertext = ciphertext[0..(ciphertext.length - remainder - 1)]
        return new String(cipher.doFinal(ciphertext), "UTF-8")
    } catch (Exception e256) {
        try {
            byte[] key = generateEncryptionKey128(euid)
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(IV))
            int remainder = ciphertext.length % 16
            if (remainder > 0) ciphertext = ciphertext[0..(ciphertext.length - remainder - 1)]
            return new String(cipher.doFinal(ciphertext), "UTF-8")
        } catch (Exception e128) {
            throw new Exception("Decryption failed: ${e128.message}")
        }
    }
}

// Version
  @Field static final String SALUSGATEWAY_COMPONENT_NAME = "Salus_Gateway_Connector app"
  @Field static final String SALUSGATEWAY_COMPONENT_VERSION = "0.1.15"
  @Field static final String SALUSGATEWAY_PACKAGE_VERSION = "0.1.10"
  @Field static final String SALUSGATEWAY_BUILD_VERSION = "Salus_Gateway_Connector app version ${SALUSGATEWAY_COMPONENT_VERSION} (package ${SALUSGATEWAY_PACKAGE_VERSION})"
  @Field static final Integer POLL_INTERVAL_MINUTES = 5
  @Field static final Integer MAX_COMMAND_RETRIES = 3
  @Field static final List<Integer> COMMAND_RETRY_DELAYS = [5, 15, 30]

definition (
     name: "Salus Gateway Connector",
     namespace: "Salus_for_Hubitat",
     author: "rmsppu@github.com",
     description: "Connects to Salus Universal Gateway to manage thermostats and relay zones",
     category: "Convenience",
     menu: "Integrations",
     version: "0.1.8",
     appVersion: "0.1.8"
 )

 preferences { page name: "pageMain" }

void installed() { log.info "${SALUSGATEWAY_BUILD_VERSION} installed"; initialize() }

void updated() {
    log.info "${SALUSGATEWAY_BUILD_VERSION} updated"
    if (!settings) { log.debug "No settings in updated()"; return }
    // Sync settings to state
    state.gatewayIP = settings.gatewayIP?.trim() ?: ""
    state.euidToken = settings.euidToken?.trim() ?: ""
    log.debug "updated: gatewayIP=${state.gatewayIP}, euidToken=${state.euidToken?.size() > 0 ? 'set' : 'empty'}"
    if (settings.resetConnection) {
        log.info "Manual connection reset"
        atomicState.failedConnectionAttempts = 0
        setGatewayStatus("connection_reset")
        runIn(1, "pollGatewayStatus")
        return
    }
    if (settings.enableDebug) {
        state.debugEnabled = true
        unschedule("disableDebugLogging")
        if (!settings.enablePersistentDebug) runIn(1800, "disableDebugLogging")
    } else {
        state.debugEnabled = false
        unschedule("disableDebugLogging")
    }
    if (settings.gatewayIP?.trim() && settings.euidToken?.trim()) {
        runAutoConnectivityTests()
        return
    }
    if (!state.testConnectionResult?.success) { log.debug "IP test not passed"; return }
    if (!state.euidTestResult?.success) { log.debug "EUID test not passed"; return }
    initialize()
}

 void runAutoConnectivityTests() {
     log.info "Running auto connectivity tests..."
     state.testConnectionResult = null
     state.euidTestResult = null
     testIpConnectivity(settings.gatewayIP)
 }

  void testConnectionBtn() { testIpConnectivity(settings.gatewayIP) }
  void testEuidBtn() { testEuidCommunication(settings.gatewayIP, settings.euidToken) }
  void pollNowBtn() { log.info "Manual poll triggered"; fetchGatewayData() }

  void appButtonHandler(String buttonName) {
      if (buttonName == "testConnectionBtn") testConnectionBtn()
      else if (buttonName == "testEuidBtn") testEuidBtn()
      else if (buttonName == "pollNowBtn") pollNowBtn()
  }

  String validateEuid(String value) {
      if (!value) return "EUID required"
      if (value.size != 16) return "EUID must be 16 chars"
      if (!value.matches(/^[0-9A-Fa-f]{16}$/)) return "EUID must be hex only"
      def first = value.charAt(0)
      if ((1..<value.size).every { value.charAt(it) == first }) return "EUID cannot be all same char"
      return null
  }

  Boolean validateSettings() {
      Boolean v = true
      if (!settings.gatewayIP?.trim() || !(settings.gatewayIP =~ /^(\d{1,3}\.){3}\d{1,3}$|^([a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}$/)) { log.warn "Invalid IP"; v=false }
      if (!settings.euidToken?.trim() || !settings.euidToken.matches(/^[0-9A-Fa-f]{16}$/)) { log.warn "Invalid EUID"; v=false }
      if (settings.pollInterval && ![1,2,5,10,15,30].contains(settings.pollInterval as int)) { settings.pollInterval = POLL_INTERVAL_MINUTES }
      if (settings.httpTimeout && ![5,10,15,20,30].contains(settings.httpTimeout as int)) { settings.httpTimeout = 10 }
      if (settings.temperatureUnit && !["C","F"].contains(settings.temperatureUnit)) { settings.temperatureUnit = "C" }
      return v
  }

  void initialize() {
      unschedule()
      state.gatewayIP = settings.gatewayIP?.trim() ?: ""
      state.euidToken = settings.euidToken?.trim() ?: ""
      if (!state.pollInterval || ![1,2,5,10,15,30,60,120,180,240,360,480].contains(state.pollInterval as int)) state.pollInterval = POLL_INTERVAL_MINUTES
      if (!state.httpTimeout) state.httpTimeout = 10
      if (!state.temperatureUnit) state.temperatureUnit = "C"
      if (!state.deviceMap) state.deviceMap = [:]
      atomicState.failedConnectionAttempts = 0
      log.debug "initialize: gatewayIP=${state.gatewayIP}, euidToken=${state.euidToken?.size() > 0 ? 'set' : 'empty'}"
      if (state.gatewayIP?.trim() && state.euidToken?.trim()) {
          connectToGateway()
          scheduleStatusPolling()
      }
  }

def pageMain() {
    dynamicPage(name: "pageMain", uninstall: true, install: true) {
        section("Salus Gateway Configuration") {
            input "gatewayIP", "string", title: "Gateway IP", description: "IP/hostname of Salus UG600", required: true
            input "euidToken", "string", title: "EUID Token", description: "16 hex chars from gateway label", required: true, secure: true, validator: "validateEuid"
            input "pollInterval", "enum", title: "Poll Interval (min)", options: [1:"1",2:"2",5:"5",10:"10",15:"15",30:"30",60:"60 (1hr)",120:"120 (2hr)",240:"240 (4hr)",480:"480 (8hr)"], defaultValue: 5
            input "httpTimeout", "enum", title: "HTTP Timeout (sec)", options: [5:"5",10:"10",15:"15",20:"20",30:"30"], defaultValue: 10
            input "temperatureUnit", "enum", title: "Temp Unit", options: ["C":"°C","F":"°F"], defaultValue: "C"
            if (settings?.gatewayIP) input "testConnectionBtn", "button", title: "Test IP", submitOnChange: false
            if (state.testConnectionResult) {
                if (state.testConnectionResult.success) paragraph "✅ IP test OK"
                else paragraph "❌ IP test failed: ${state.testConnectionResult.message}"
            }
        }
        section("EUID / Logical Test") {
            if (state.testConnectionResult?.success && settings?.euidToken)
                input "testEuidBtn", "button", title: "Test EUID", submitOnChange: false
            if (state.euidTestResult) {
                if (state.euidTestResult.success) paragraph "✅ EUID test OK"
                else paragraph "❌ EUID failed: ${state.euidTestResult.message}"
            }
        }
        section("Connection Status") {
            paragraph "Status: ${state.gatewayStatus ?: 'unknown'}"
            paragraph "Devices: ${state.deviceMap?.size() ?: 0}"
            def a = atomicState.failedConnectionAttempts ?: 0
            if (a > 0) paragraph "Failed attempts: ${a}"
            if (state.gatewayStatus == "gateway_unreachable") {
                paragraph "Gateway unreachable - polling paused"
                input "resetConnection", "bool", title: "Reset & Resume", description: "Reset counter and retry", defaultValue: false
            } else {
                input "pollNowBtn", "button", title: "Poll Now", description: "Manually trigger device discovery", submitOnChange: false
            }
        }
        section("Version") {
            paragraph "Component: ${SALUSGATEWAY_COMPONENT_VERSION} | Package: ${SALUSGATEWAY_PACKAGE_VERSION}"
            paragraph "Build: ${SALUSGATEWAY_BUILD_VERSION}"
        }
        section("Debug Logging") {
            input "enableDebug", "bool", title: "Enable Debug", description: "Auto-disables after 30 min", defaultValue: false
            if (settings?.enableDebug) {
                paragraph "⚠️ Persistent debug may affect performance"
                input "enablePersistentDebug", "bool", title: "Persistent Debug", description: "Keep debug on permanently", defaultValue: false
            }
        }
    }
}

  def fetchGatewayData() {
      if (!(state.gatewayIP?.trim() && state.euidToken?.trim())) return null
      log.debug "Fetching from ${state.gatewayIP}"
      try {
          String rb = '{"requestAttr":"readall"}'
          byte[] enc = encryptPayload(rb, state.euidToken)
          log.debug "Sending poll request, payload size: ${enc.length}"
          def p = [uri:"http://${state.gatewayIP}:80/deviceid/read", contentType:"text/css", body:enc, headers:["content-type":"application/json"], timeout:state.httpTimeout, textParser:false]
          httpPost(p) { response -> 
              log.debug "Poll response received: status=${response?.status}"
              handleGatewayResponse(response) 
          }
          return null
      } catch (e) { log.error "Fetch error: ${e}"; return null }
  }

  void handleGatewayResponse(response) {
      log.debug "handleGatewayResponse called: status=${response?.status}"
      if (response == null) { log.error "Response is null"; return }
      log.debug "Response: ${response.status}"
     if (response.status < 0) { log.error "Network: ${response.errorMessage}"; setGatewayStatus("network_error"); scheduleRetryPoll(); return }
     if (response.status != 200) { log.warn "HTTP ${response.status}"; setGatewayStatus("http_error_${response.status}"); scheduleRetryPoll(); return }
     try {
         def raw = response.data
         byte[] rd
         if (raw instanceof String) rd = raw.decodeBase64()
         else if (raw instanceof byte[]) rd = raw
         else if (raw instanceof java.io.InputStream) {
             ByteArrayOutputStream baos = new ByteArrayOutputStream()
             byte[] buf = new byte[1024]; int len
             while ((len = raw.read(buf)) != -1) baos.write(buf, 0, len)
             rd = baos.toByteArray()
         } else throw new Exception("Bad data type: ${raw?.class?.name}")
         String dec = decryptPayload(rd, state.euidToken)
         def pd = new JsonSlurper().parseText(dec)
          if (settings?.enablePersistentDebug == true || state?.debugEnabled == true) log.debug "Response keys: ${pd?.keySet()?.join(',')}"
         if (!pd || !(pd instanceof Map)) throw new Exception("Invalid JSON")
         Map cl = [:], sw = [:]
         if (pd.id && pd.id instanceof List) {
// 	     log.debug "pd.id exists, attempting to map it"
             pd.id.each { o ->
//                  if (!(o instanceof Map))  { log.debug "pid.id !(o instanceof Map)" ; return }
                 def d = o.data, dl = o.DeviceL, zdo = o.sZDO, th = o.sIT600TH, wc = o.sIT600WC
                 if (!d || !d.UniID) return
                  def uid = d.UniID.toLowerCase()
                  def dt = d.DeviceType?.toInteger() ?: -1
                  def dst = dl?.DeviceSubType?.toInteger() ?: -1
                  def dn = "Unknown"
                 if (zdo && zdo.DeviceName) { try { dn = new JsonSlurper().parseText(zdo.DeviceName).deviceName ?: "Unknown" } catch(e) { dn = zdo.DeviceName } }
                 def m = dl?.ModelIdentifier_i ?: "Unknown"
                 if (dt == 100 && dst == 12) {
                     cl[uid] = [id:uid, name:dn, model:m, type:"thermostat", currentTemperature:th?.LocalTemperature_x100?(th.LocalTemperature_x100/100.0):null, targetTemperature:th?.HeatingSetpoint_x100?(th.HeatingSetpoint_x100/100.0):null,
                         presetMode:th?.HoldType!=null?[0:"follow_schedule",1:"permanent_hold",2:"temporary_hold",3:"standby",4:"away"].get(th.HoldType,"follow_schedule"):"follow_schedule",
                         hvacMode:th?.SystemMode!=null?[0:"off",4:"heat"].get(th.SystemMode,"off"):"off",
                         hvacAction:th?.HeatingControl!=null?[0:"off",1:"heating"].get(th.HeatingControl,"off"):"off",
                         isLocked:th?.LockKey!=null?(th.LockKey==1):false]
                 } else if (dt == 100 && dst == 128) {
                     sw[uid] = [id:uid, name:dn, model:m, type:"switch", state:"unknown"]
                 }
             }
         } else if (pd.climate) {
//              log.debug "in (pd.climate)"
             if (pd.climate instanceof Map) cl = pd.climate
             else if (pd.climate instanceof List) pd.climate.eachWithIndex { it, i -> if (it instanceof Map && it.id) cl[it.id]=it else if (it instanceof Map) cl["climate_${i}"]=it }
         }
         if (pd.switch) {
//              log.debug "in (pd.switch)"
             if (pd.switch instanceof Map) sw = pd.switch
             else if (pd.switch instanceof List) pd.switch.eachWithIndex { it, i -> if (it instanceof Map && it.id) sw[it.id]=it else if (it instanceof Map) sw["switch_${i}"]=it }
         }
//          log.debug "Parsed devices: climate=${cl.size()}, switch=${sw.size()}"
         processGatewayData([climate:cl, switch:sw])
         setGatewayStatus("connected")
         state.consecutiveFailures = 0
     } catch (Exception e) { log.error "Response error: ${e}"; setGatewayStatus("data_error"); scheduleRetryPoll() }
 }

 void scheduleRetryPoll() {
     int a = (atomicState.failedConnectionAttempts ?: 0) + 1
     atomicState.failedConnectionAttempts = a
     int max = 5
     if (a <= max) {
         int d = Math.min(30 * (2 ** (a-1)), 480)
         log.info "Retry in ${d}s (${a}/${max})"
         runIn(d, "pollGatewayStatus")
     } else {
         log.error "Max failures - circuit breaker"
         setGatewayStatus("gateway_unreachable")
         if (!atomicState.circuitBreakerScheduled) { atomicState.circuitBreakerScheduled = true; runIn(3600, "resetCircuitBreaker"); log.info "Circuit breaker - recovery in 1hr" }
     }
 }

 void resetCircuitBreaker() {
     log.info "Circuit breaker recovery"
     atomicState.circuitBreakerScheduled = false
     atomicState.failedConnectionAttempts = 0
      if (state.gatewayIP?.trim() && state.euidToken?.trim()) connectToGateway()
 }

 Boolean connectToGateway() {
      if (!(state.gatewayIP?.trim() && state.euidToken?.trim())) { setGatewayStatus("not configured"); return false }
     setGatewayStatus("connecting")
     try { pollGatewayStatus(); setGatewayStatus("connected"); return true } catch(e) { log.error "Connect failed: ${e}"; setGatewayStatus("failed"); return false }
 }

 void disconnectFromGateway() { setGatewayStatus("disconnected") }
 void setGatewayStatus(String s) { state.gatewayStatus = s; state.lastUpdate = s=="connected"?new Date().format("yyyy-MM-dd HH:mm:ss"):null }

  void scheduleStatusPolling() {
      unschedule("pollGatewayStatus")
      int i = settings?.pollInterval ?: POLL_INTERVAL_MINUTES
      // Validate poll interval - only allow specific values that work with Hubitat scheduling
      if (![1,2,5,10,15,30,60,120,180,240,360,480].contains(i)) {
          log.warn "Invalid poll interval ${i}, defaulting to ${POLL_INTERVAL_MINUTES}"
          i = POLL_INTERVAL_MINUTES
      }
      if (i <= 60) {
          if (i == 1) runEvery1Minute("pollGatewayStatus")
          else if (i == 2) runEvery2Minutes("pollGatewayStatus")
          else if (i == 5) runEvery5Minutes("pollGatewayStatus")
          else if (i == 10) runEvery10Minutes("pollGatewayStatus")
          else if (i == 15) runEvery15Minutes("pollGatewayStatus")
          else if (i == 30) runEvery30Minutes("pollGatewayStatus")
          else if (i == 60) runEvery1Hour("pollGatewayStatus")
          else schedule("0 */${i} * * * *", "pollGatewayStatus")
      } else {
          def hours = i / 60
          if (hours == 1) runEvery1Hour("pollGatewayStatus")
          else if (hours == 2) runEvery2Hours("pollGatewayStatus")
          else if (hours == 4) runEvery4Hours("pollGatewayStatus")
          else if (hours == 8) runEvery8Hours("pollGatewayStatus")
          else schedule("0 0 */${hours} * * *", "pollGatewayStatus")
      }
      log.debug "Polling every ${i} min"
  }

 void pollGatewayStatus() {
     log.debug "Polling gateway"
      if (!(state.gatewayIP?.trim() && state.euidToken?.trim())) { log.warn "Not configured"; return }
     fetchGatewayData()
 }

 void testIpConnectivity(String ip) {
     try {
         def p = [uri:"http://${ip}:80/", timeout:5]
         httpGet(p) { response -> ipConnectivityResponseHandler(response) }
     } catch (e) {
         log.debug "httpGet exception: ${e}"
          def em = e.message.toLowerCase(), layer="unknown", det=e.message
          boolean isDns = em.contains("unknownhost") || em.contains("dns")
          if (isDns) { layer="layer3_dns"; det="DNS failed for '${ip}'" }
          else {
              boolean isConnRefused = em.contains("connection refused") || em.contains("connectexception")
              if (isConnRefused) { layer="layer4_tcp"; det="TCP refused for '${ip}'" }
              else if (em.contains("timeout")) { layer="layer4_tcp"; det="TCP timeout for '${ip}'" }
              else if (em.contains("404")) { layer="layer7_http"; det="HTTP 404 - reachable" }
              else {
                  boolean isServerError = em.contains("500") || em.contains("502") || em.contains("503") || em.contains("504")
                  if (isServerError) { layer="layer7_http"; det="Server error: ${e}" }
              }
          }
          boolean isDnsOrTcp = (layer == "layer3_dns" || layer == "layer4_tcp")
          boolean isHttp404 = (layer == "layer7_http" && det.contains("404"))
          def mock = [status: isDnsOrTcp ? -1 : (isHttp404 ? 404 : 0), data:null, errorMessage:det, failureLayer:layer]
         ipConnectivityResponseHandler(mock)
     }
 }

 void ipConnectivityResponseHandler(response) {
     log.debug "IP test: ${response.status}"
     Map r
     if (response.status < 0) r = [success:false, message:response.errorMessage?:"Network error", failureLayer:response.failureLayer?:"layer4_tcp"]
     else if (response.status >= 200 && response.status < 500) r = [success:true, message:"Gateway reachable", failureLayer:"none"]
     else r = [success:false, message:"HTTP ${response.status}", failureLayer:"layer7_http"]
     log.debug "IP result: ${r}"
     state.testConnectionResult = r
     runIn(1, "refreshPage")
      if (r.success && settings.euidToken?.trim()) { log.info "IP OK, auto EUID test"; testEuidCommunication(settings.gatewayIP, settings.euidToken) }
 }

  void testEuidCommunication(String ip, String euid) {
      if (!euid?.matches(/^[0-9A-Fa-f]{16}$/)) { state.euidTestResult = [success:false, message:"Invalid EUID"]; return }
      log.debug "testEuidCommunication: EUID first2=${euid[0..1]}, last2=${euid[-2..-1]}"
      String rb = '{"requestAttr":"readall"}'
      byte[] enc = encryptPayload(rb, euid)
      def p = [uri:"http://${ip}:80/deviceid/read", contentType:"text/css", body:enc, headers:["content-type":"application/json"], timeout:state.httpTimeout, textParser:false]
      try { 
          httpPost(p) { response -> euidTestResponseHandler(response, euid) } 
      } catch(e) { log.error "httpPost error: ${e}"; throw e }
  }

  void euidTestResponseHandler(response, String euid) {
      log.debug "euidTestResponseHandler: EUID first2=${euid[0..1]}, last2=${euid[-2..-1]}"
     Map r
     if (response.data instanceof String) log.debug "Data (String): ${response.data.substring(0, Math.min(200, response.data.length()))}"
     else if (response.data instanceof byte[]) log.debug "Data (bytes): ${response.data[0..Math.min(99, response.data.length-1)].collect{String.format('%02x',it)}.join(' ')}"
     else if (response.data instanceof java.io.InputStream) log.debug "Data is InputStream"
     if (response.status < 0) r = [success:false, message:response.errorMessage?:"Network error", failureLayer:"layer4_tcp"]
     else if (response.status == 200) {
         try {
             log.debug "Decrypting EUID response"
             def raw = response.data
             byte[] rd
             if (raw instanceof String) rd = raw.decodeBase64()
             else if (raw instanceof byte[]) rd = raw
             else if (raw instanceof java.io.InputStream) {
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()
                 byte[] buf = new byte[1024]; int len
                 while ((len = raw.read(buf)) != -1) baos.write(buf, 0, len)
                 rd = baos.toByteArray()
                 log.debug "Converted, len: ${rd.length}"
                 log.debug "First 32: ${rd[0..Math.min(31, rd.length-1)].collect{String.format('%02x',it)}.join(' ')}"
                 try { log.debug "As UTF-8: ${new String(rd,'UTF-8').substring(0, Math.min(200, rd.length))}" } catch(e) { log.debug "Not UTF-8" }
             } else throw new Exception("Bad type: ${raw?.class?.name}")
              String dec = decryptPayload(rd, euid)
             log.debug "Decrypted: ${dec?.length()}, first 200: ${dec?.substring(0, Math.min(200, dec?.length()))}"
             def pd = new JsonSlurper().parseText(dec)
             if (!pd || !(pd instanceof Map)) throw new Exception("Not JSON object")
             log.debug "Keys: ${pd?.keySet()?.join(',')}"
             r = [success:true, message:"EUID test OK", failureLayer:"none"]
         } catch (Exception e) {
             r = [success:false, message:"EUID decrypt error: ${e.message}. Verify EUID.", failureLayer:"layer7_crypto"]
             log.error "Decrypt error: ${e}"
         }
     } else if (response.status >= 400 && response.status < 500) r = [success:false, message:"HTTP ${response.status}: client error", failureLayer:"layer7_http"]
     else if (response.status >= 500) r = [success:false, message:"HTTP ${response.status}: server error", failureLayer:"layer7_http"]
     else r = [success:false, message:"HTTP ${response.status}", failureLayer:"unknown"]
     state.euidTestResult = r
     runIn(1, "refreshPage")
 }

 void refreshPage() { log.debug "Page refresh" }

 void processGatewayData(Map gd) {
     if (!gd) return
     gd.climate?.each { id, d ->
         if (state.deviceMap?.containsKey(id)) { updateClimateChildDevice(id, d); sendEventToChild(id, d, "climate") }
         else createClimateChildDevice(id, d)
     }
     gd.switch?.each { id, d ->
         if (state.deviceMap?.containsKey(id)) { updateSwitchChildDevice(id, d); sendEventToChild(id, d, "switch") }
         else createSwitchChildDevice(id, d)
     }
     cleanupRemovedDevices(gd)
 }

void sendEventToChild(String id, Map d, String type) {
      def info = getDeviceInfo(id)
      if (info && info.childAppName) {
          def child = getChildApp(info.childAppName)
          if (child) {
              try { child.handleGatewayUpdate(d, type) } catch(e) { log.warn "Child event error: ${e}" }
          }
      }
  }

  Map getDeviceInfo(String id) {
      return state.deviceMap?.get(id)
  }

void createClimateChildDevice(String id, Map d) {
      log.info "Creating thermostat: ${d.name} (${id})"
      try {
        def child = addChildApp("Salus_for_Hubitat", "Salus Thermostat Controller", d.name, [deviceId:id, deviceName:d.name, deviceModel:d.model, temperatureUnit:state.temperatureUnit])
        state.deviceMap[id] = [childAppId:child.id, childAppName:"${child.namespace}:${child.name}", virtualDni:"salus_thermostat_${id}"]
        log.info "Created thermostat child app id=${child?.id}, name=${child?.namespace}:${child?.name}"
      } catch (Exception e) { log.error "Failed to create thermostat child: ${e}" }
  }

void updateClimateChildDevice(String id, Map d) {
      def info = getDeviceInfo(id)
      if (info && info.childAppName) {
          def child = getChildApp(info.childAppName)
          if (child) { try { child.updateDeviceState(d, "climate") } catch(e) { log.warn "Update climate error: ${e}" } }
      }
  }

void createSwitchChildDevice(String id, Map d) {
      log.info "Creating switch: ${d.name} (${id})"
      try {
        def child = addChildApp("Salus_for_Hubitat", "Salus Switch Controller", d.name, [deviceId:id, deviceName:d.name, deviceModel:d.model])
        state.deviceMap[id] = [childAppId:child.id, childAppName:"${child.namespace}:${child.name}", virtualDni:"salus_switch_${id}"]
        log.info "Created switch child app id=${child?.id}, name=${child?.namespace}:${child?.name}"
      } catch (Exception e) { log.error "Failed to create switch child: ${e}" }
  }

void updateSwitchChildDevice(String id, Map d) {
      def info = getDeviceInfo(id)
      if (info && info.childAppName) {
          def child = getChildApp(info.childAppName)
          if (child) { try { child.updateDeviceState(d, "switch") } catch(e) { log.warn "Update switch error: ${e}" } }
      }
  }

void cleanupRemovedDevices(Map gd) {
      def current = (gd.climate?.keySet() ?: []) + (gd.switch?.keySet() ?: [])
      state.deviceMap?.keySet()?.each { id ->
          if (!current.contains(id)) {
              def info = state.deviceMap[id]
              if (info?.childAppName) {
                  def child = getChildApp(info.childAppName)
                  if (child) { try { child.uninstall() } catch(e) { log.warn "Uninstall child error: ${e}" } }
              }
              state.deviceMap.remove(id)
              log.info "Removed device: ${id}"
          }
      }
  }

 void executeGatewayCommandWithRetry(String deviceId, String command, Map params, int retry=0) {
     if (retry > MAX_COMMAND_RETRIES) { log.error "Max retries for ${command}"; sendEvent("command_failed", [deviceId:deviceId, command:command, error:"Max retries"]); return }
     try {
         def result = executeGatewayCommand(deviceId, command, params)
         if (result?.success) { log.info "${command} OK"; sendEvent("command_confirmed", [deviceId:deviceId, command:command]) }
         else { throw new Exception(result?.message?:"Failed") }
     } catch (Exception e) {
         log.warn "${command} failed (retry ${retry+1}): ${e}"
         runIn(COMMAND_RETRY_DELAYS[Math.min(retry, COMMAND_RETRY_DELAYS.size()-1)], { executeGatewayCommandWithRetry(deviceId, command, params, retry+1) })
     }
 }

 Map executeGatewayCommand(String id, String cmd, Map p) {
      if (!(state.gatewayIP?.trim() && state.euidToken?.trim())) return [success:false, message:"Not configured"]
     String rb
     switch (cmd.toLowerCase()) {
         case "settemp": case "setheatingsetpoint":
             double t = convertFromPreferredUnit(p.value, state.temperatureUnit)
             int tx = Math.round(t * 100)
             rb = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${id}\"},\"sIT600TH\":{\"SetHeatingSetpoint_x100\":${tx}}}] }"
             break
         case "off": case "turnoff": rb = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${id}\"},\"sOnOffS\":{\"SetOnOff\":0}}]}"; break
         case "on": case "turnon": rb = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${id}\"},\"sOnOffS\":{\"SetOnOff\":1}}]}"; break
         case "setpresetmode": case "preset":
             def pr = p.value?.toString()?.toLowerCase()
             def ht = [follow_schedule:"STANDBY", permanent_hold:"PERMANENT_HOLD", standby:"OFF", away:"AWAY"].get(pr, "STANDBY")
             rb = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${id}\"},\"sIT600TH\":{\"SetHoldType\":\"${ht}\"}}]}"
             break
         case "setthermostatlock": case "lock":
             def lk = p.value ?: false
             rb = "{\"requestAttr\":\"write\",\"id\":[{\"data\":{\"UniID\":\"${id}\"},\"sTherUIS\":{\"SetLockKey\":${lk?1:0}}}] }"
             break
         default: return [success:false, message:"Unknown cmd: ${cmd}"]
     }
     if (!rb) return [success:false, message:"Bad rb for ${cmd}"]
     byte[] enc = encryptPayload(rb, state.euidToken)
     def hp = [uri:"http://${state.gatewayIP}:80/deviceid/write", contentType:"text/css", body:enc, headers:["content-type":"application/json"], timeout:state.httpTimeout, textParser:false]
     httpPost(hp) { response ->
         if (response.status == 200) {
             try {
                 def raw = response.data
                 byte[] rd = raw instanceof String ? raw.decodeBase64() : (raw instanceof byte[] ? raw : raw instanceof java.io.InputStream ? {ByteArrayOutputStream baos=new ByteArrayOutputStream(); byte[] b=new byte[1024]; int l; while((l=raw.read(b))!=-1) baos.write(b,0,l); return baos.toByteArray()}() : null)
                 if (rd) { String dec = decryptPayload(rd, state.euidToken); def pd = new JsonSlurper().parseText(dec); if (pd?.result) log.info "Cmd confirmed: ${pd.result}" }
             } catch(e) { log.debug "Confirm parse error: ${e}" }
         } else log.warn "Cmd HTTP ${response.status}"
     }
     return [success:true, message:"Sent"]
 }

 void sendEvent(String name, Map data) {
     state.deviceMap?.each { id, info ->
         if (info.childAppId) {
             def child = getChildApp("${info.childAppId}")
             if (child) { try { child.handleEvent(name, data) } catch(e) { log.warn "Event error: ${e}" } }
         }
     }
 }
