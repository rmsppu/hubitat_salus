/* Id: df0bdb1 */
/* Date: 2026-12-31 21:46:53 */

/**
 * HubitatShim.groovy - Hubitat API Shim for Standalone Execution
 * 
 * Provides implementations of Hubitat platform APIs so that Hubitat Groovy code
 * (SalusCommon.groovy, SalusGatewayConnector.groovy, etc.) can run unmodified
 * on a standard Linux computer with Groovy.
 * 
 * This shim provides:
 * - Synchronous HTTP client (httpPost, httpGet) using Apache HttpClient
 * - Logging (log.debug, log.info, log.warn, log.error)
 * - State management (state Map)
 * - Settings access (settings Map)
 * - Scheduling stubs (runIn, runEveryXMinutes, schedule, unschedule) as no-ops
 * - Base64 encoding/decoding helpers
 */

// =============================================================================
// Version Numbers - Maintained manually or by release script
// =============================================================================
// COMPONENT_VERSION: Increment when THIS FILE changes (per-source-code version)
// PACKAGE_VERSION: Increment on ANY git push (overall release version)
@Field static final String HUBITATSHIM_COMPONENT_NAME = "Hubitat_Shim library"
@Field static final String HUBITATSHIM_COMPONENT_VERSION = "0.1.6"
@Field static final String HUBITATSHIM_PACKAGE_VERSION = "0.1.10"
@Field static final String HUBITATSHIM_BUILD_VERSION = "Hubitat_Shim library version ${HUBITATSHIM_COMPONENT_VERSION} (package ${HUBITATSHIM_PACKAGE_VERSION})"

// For hubitat-deploy version parsing
def appVersion() { return "0.1.6" }

@Grapes([
    @Grab(group='org.apache.httpcomponents', module='httpclient', version='4.5.14'),
    @Grab(group='org.apache.httpcomponents', module='httpcore', version='4.4.16'),
    @Grab(group='commons-codec', module='commons-codec', version='1.15')
])

import org.apache.http.impl.client.HttpClientBuilder
import org.apache.http.client.methods.HttpPost
import org.apache.http.client.methods.HttpGet
import org.apache.http.entity.ByteArrayEntity
import org.apache.http.util.EntityUtils
import org.apache.http.Header
import org.apache.http.HttpResponse
import org.apache.http.impl.client.CloseableHttpClient
import org.apache.http.client.config.RequestConfig
import java.util.concurrent.TimeUnit
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import java.lang.reflect.InvocationTargetException
import groovy.transform.Field

class HubitatShim {
    // Configuration from CLI args
    final Map settings
    final Map state = [:]
    final String gatewayIP
    final String euidToken
    final int httpTimeout
    final String temperatureUnit
    final boolean debugEnabled
    
    // HTTP Client (synchronous for CLI)
    final CloseableHttpClient httpClient
    
    // Logger with levels
    final Logger log = new Logger()
    
    // JsonSlurper for response parsing
    final JsonSlurper jsonSlurper = new JsonSlurper()
    
    // Callback delegate (e.g., GatewayCommunicator) for callback methods
    Object callbackDelegate
    
    HubitatShim(Map cliArgs) {
        this.gatewayIP = cliArgs.gw
        this.euidToken = cliArgs.euid
        this.httpTimeout = cliArgs.timeout ?: 10
        this.temperatureUnit = cliArgs.unit ?: 'C'
        this.debugEnabled = cliArgs.debug ?: false
        
        this.settings = [
            gatewayIP: gatewayIP,
            euidToken: euidToken,
            pollInterval: 5,
            httpTimeout: httpTimeout,
            temperatureUnit: temperatureUnit,
            enableDebug: debugEnabled,
            enablePersistentDebug: debugEnabled
        ]
        
        // Build HTTP client with timeouts
        RequestConfig requestConfig = RequestConfig.custom()
            .setConnectTimeout(httpTimeout * 1000)
            .setSocketTimeout(httpTimeout * 1000)
            .setConnectionRequestTimeout(httpTimeout * 1000)
            .build()
        
        this.httpClient = HttpClientBuilder.create()
            .setDefaultRequestConfig(requestConfig)
            .build()
    }
    
    // ---- Hubitat API Implementations ----
    
    /**
     * Synchronous HTTP POST - mimics Hubitat's async httpPost but blocks until complete
     * @param params Map with: uri, port, path, contentType, body (byte[]), headers, timeout
     * @param callbackMethodName Name of method to call with response (called synchronously)
     * @return Map with status, data, errorMessage
     */
    def httpPost(Map params, String callbackMethodName) {
        String uri = params.uri
        int port = params.port ?: 80
        String path = params.path ?: ""
        String url = "http://${uri}:${port}${path}"
        
        log.debug "HTTP POST: $url"
        
        HttpPost request = new HttpPost(url)
        
        if (params.body) {
            request.entity = new ByteArrayEntity(params.body as byte[])
        }
        
        String contentType = params.contentType ?: "application/json"
        request.setHeader("Content-Type", contentType)
        
        if (params.headers) {
            params.headers.each { k, v ->
                request.setHeader(k, v)
            }
        }
        
        try {
            HttpResponse response = httpClient.execute(request)
            int status = response.statusLine.statusCode
            byte[] data = null
            
            if (response.entity) {
                data = EntityUtils.toByteArray(response.entity)
            }
            
            EntityUtils.consumeQuietly(response.entity)
            response.close()
            
            String errorMessage = null
            if (status >= 400) {
                errorMessage = "HTTP $status"
            }
            
            Map responseMap = [
                status: status,
                data: data,
                errorMessage: errorMessage
            ]
            
            // Call callback synchronously
            if (callbackMethodName) {
                def target = callbackDelegate ?: this
                try {
                    def method = target.metaClass.getMetaMethod(callbackMethodName, [Map] as Class[])
                    if (method) {
                        method.invoke(target, responseMap)
                    } else {
                        log.warn "Callback method not found: $callbackMethodName"
                    }
                } catch (Exception e) {
                    // Re-throw as RuntimeException so it propagates up
                    if (e instanceof InvocationTargetException && e.cause) {
                        throw e.cause
                    }
                    throw new RuntimeException("Error invoking callback $callbackMethodName: ${e.message}", e)
                }
            }
            
            return responseMap
            
        } catch (Exception e) {
            // Check if this is a callback invocation error that was already re-thrown
            if (e.message && e.message.contains("Error invoking callback")) {
                throw e
            }
            
            log.error "HTTP POST failed: ${e.message}"
            Map errorResponse = [
                status: -1,
                data: null,
                errorMessage: e.message
            ]
            
            if (callbackMethodName) {
                def target = callbackDelegate ?: this
                def callbackMethod = target."$callbackMethodName"
                if (callbackMethod) {
                    callbackMethod(errorResponse)
                }
            }
            
            return errorResponse
        }
    }
    
    /**
     * Synchronous HTTP GET - mimics Hubitat's async httpGet but blocks until complete
     * @param params Map with: uri, port, path, timeout
     * @param callbackMethodName Name of method to call with response (called synchronously)
     * @return Map with status, data, errorMessage
     */
    def httpGet(Map params, String callbackMethodName) {
        String uri = params.uri
        int port = params.port ?: 80
        String path = params.path ?: "/"
        String url = "http://${uri}:${port}${path}"
        
        log.debug "HTTP GET: $url"
        
        HttpGet request = new HttpGet(url)
        
        try {
            HttpResponse response = httpClient.execute(request)
            int status = response.statusLine.statusCode
            byte[] data = null
            
            if (response.entity) {
                data = EntityUtils.toByteArray(response.entity)
            }
            
            EntityUtils.consumeQuietly(response.entity)
            response.close()
            
            String errorMessage = null
            if (status >= 400) {
                errorMessage = "HTTP $status"
            }
            
            Map responseMap = [
                status: status,
                data: data,
                errorMessage: errorMessage
            ]
            
            // Call callback synchronously
            if (callbackMethodName) {
                def target = callbackDelegate ?: this
                try {
                    def method = target.metaClass.getMetaMethod(callbackMethodName, [Map] as Class[])
                    if (method) {
                        method.invoke(target, responseMap)
                    } else {
                        log.warn "Callback method not found: $callbackMethodName"
                    }
                } catch (Exception e) {
                    // Re-throw as RuntimeException so it propagates up
                    if (e instanceof InvocationTargetException && e.cause) {
                        throw e.cause
                    }
                    throw new RuntimeException("Error invoking callback $callbackMethodName: ${e.message}", e)
                }
            }
            
            return responseMap
            
        } catch (Exception e) {
            // Check if this is a callback invocation error that was already re-thrown
            if (e.message && e.message.contains("Error invoking callback")) {
                throw e
            }
            
            log.error "HTTP GET failed: ${e.message}"
            Map errorResponse = [
                status: -1,
                data: null,
                errorMessage: e.message
            ]
            
            if (callbackMethodName) {
                def target = callbackDelegate ?: this
                def callbackMethod = target."$callbackMethodName"
                if (callbackMethod) {
                    callbackMethod(errorResponse)
                }
            }
            
            return errorResponse
        }
    }
    
    // ---- Scheduling Stubs (no-ops for CLI) ----
    
    def runIn(int seconds, String method) {
        log.debug "runIn($seconds, $method) - no-op in CLI mode"
    }
    
    def runEvery1Minute(String method) {
        log.debug "runEvery1Minute($method) - no-op in CLI mode"
    }
    
    def runEvery2Minutes(String method) {
        log.debug "runEvery2Minutes($method) - no-op in CLI mode"
    }
    
    def runEvery5Minutes(String method) {
        log.debug "runEvery5Minutes($method) - no-op in CLI mode"
    }
    
    def runEvery10Minutes(String method) {
        log.debug "runEvery10Minutes($method) - no-op in CLI mode"
    }
    
    def runEvery15Minutes(String method) {
        log.debug "runEvery15Minutes($method) - no-op in CLI mode"
    }
    
    def runEvery30Minutes(String method) {
        log.debug "runEvery30Minutes($method) - no-op in CLI mode"
    }
    
    def schedule(String cron, String method) {
        log.debug "schedule($cron, $method) - no-op in CLI mode"
    }
    
    def unschedule(String method = null) {
        log.debug "unschedule($method) - no-op in CLI mode"
    }
    
    // ---- State Management ----
    
    def getState() {
        return state
    }
    
    def setState(Map newState) {
        state.putAll(newState)
    }
    
    // ---- Settings Access ----
    
    def getSettings() {
        return settings
    }
    
    // ---- Base64 Helpers (mimic Hubitat's .encodeBase64()/.decodeBase64()) ----
    
    static String encodeBase64(byte[] data) {
        return data.encodeBase64().toString()
    }
    
    static byte[] decodeBase64(String str) {
        return str.decodeBase64()
    }
    
    // ---- Logger ----
    
    class Logger {
        void debug(String msg) { 
            if (debugEnabled) System.err.println "[DEBUG] $msg" 
        }
        void info(String msg) { System.err.println "[INFO]  $msg" }
        void warn(String msg) { System.err.println "[WARN]  $msg" }
        void error(String msg) { System.err.println "[ERROR] $msg" }
    }
    
    // ---- Cleanup ----
    
    void close() {
        try {
            httpClient.close()
        } catch (Exception e) {
            log.warn "Error closing HTTP client: ${e.message}"
        }
    }
}

// Make Base64 methods available on byte[] and String (mimic Hubitat)
byte[].metaClass.encodeBase64 = { -> HubitatShim.encodeBase64(delegate) }
String.metaClass.decodeBase64 = { -> HubitatShim.decodeBase64(delegate) }