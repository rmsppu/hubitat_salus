/* Id: f61d23b */
/* Date: 2026-12-03 17:41:17 */
/* Commit: 300 */

/**
 * local2gateway - Standalone Salus Gateway CLI Tool
 * 
 * Tests communication with Salus UG600 gateway using Hubitat protocol logic.
 * This tool simulates the Hubitat platform to test the hubitat_salus project.
 * 
 * Usage:
 *   local2gateway --gw <gateway_ip> --euid <euid> <command> [options]
 * 
 * Commands:
 *   test-ip          Test IP connectivity to gateway
 *   test-euid        Test EUID/encryption communication
 *   list             List all discovered devices
 *   info             Get detailed info for a device (requires --device)
 *   settemp <temp>   Set temperature setpoint (requires --device)
 *   off              Turn off device (requires --device)
 *   on               Turn on device (requires --device)
 *   preset <mode>    Set preset mode (requires --device)
 *   lock <true|false> Set thermostat lock (requires --device)
 * 
 * Options:
 *   --gw, --gateway     Gateway hostname or IP address (required)
 *   --euid              Gateway EUID (16 hex characters) (required)
 *   --device            Device name or ID for device-specific commands
 *   --timeout           HTTP timeout in seconds (default: 10)
 *   --unit              Temperature unit: C or F (default: C)
 *   --debug             Enable debug logging
 *   --help, -h          Show help
 * 
 * Examples:
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef test-ip
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef test-euid
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef list
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" info
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" settemp 24
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" off
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "Zone 1" on
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" preset permanent_hold
 *   local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" lock true
 */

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
import org.apache.http.client.config.RequestConfig
import org.apache.http.impl.client.CloseableHttpClient
import org.apache.http.HttpResponse
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import groovy.lang.GroovyClassLoader

class Local2Gateway {
    
    static void main(String[] args) {
        new Local2Gateway().run(args)
    }
    
    void run(String[] args) {
        // ---- Manual CLI Argument Parsing ----
        def argsList = args.toList()
        def options = [
            gw: null,
            euid: null,
            device: null,
            timeout: 10,
            unit: 'C',
            debug: false,
            help: false
        ]
        
        def i = 0
        boolean doneParsingOptions = false
        while (i < argsList.size() && !doneParsingOptions) {
            def arg = argsList[i]
            switch (arg) {
                case '-h':
                case '--help':
                    options.help = true
                    i++
                    break
                case '-gw':
                case '--gateway':
                case '--gw':
                    options.gw = argsList[++i]
                    i++
                    break
                case '--euid':
                    options.euid = argsList[++i]
                    i++
                    break
                case '--device':
                    options.device = argsList[++i]
                    i++
                    break
                case '--timeout':
                    options.timeout = argsList[++i] as Integer
                    i++
                    break
                case '--unit':
                    options.unit = argsList[++i]
                    i++
                    break
                case '--debug':
                    options.debug = true
                    i++
                    break
                default:
                    if (!arg.startsWith('-')) {
                        // Remaining args are command + command args - stop parsing options
                        doneParsingOptions = true
                    } else {
                        System.err.println "Unknown option: $arg"
                        System.exit(1)
                    }
            }
        }
        
        // Remaining args after options are command and its arguments
        def remainingArgs = (i < argsList.size()) ? argsList[i..-1] : []
        def command = remainingArgs ? remainingArgs.first().toLowerCase() : "help"
        def commandArgs = remainingArgs.size() > 1 ? remainingArgs[1..-1] : []
        
        // Handle help first
        if (options.help || command == "help") {
            printUsage()
            System.exit(0)
        }
        
        // Validate required options
        if (!options.gw) {
            System.err.println "Error: --gw (gateway IP/hostname) is required"
            printUsage()
            System.exit(1)
        }
        if (!options.euid) {
            System.err.println "Error: --euid (gateway EUID) is required"
            printUsage()
            System.exit(1)
        }
        
        // Validate EUID format
        if (!options.euid.matches(/^[0-9A-Fa-f]{16}$/)) {
            System.err.println "Error: EUID must be 16 hex characters"
            System.exit(1)
        }
        
        // Validate temperature unit
        if (!['C', 'F'].contains(options.unit.toUpperCase())) {
            System.err.println "Error: Temperature unit must be C or F"
            System.exit(1)
        }
        
        // ---- Load HubitatShim using GroovyClassLoader ----
        def gcl = new GroovyClassLoader(this.class.classLoader)
        def hubitatShimClass = gcl.parseClass(new File("HubitatShimLib.groovy").text)
        
        // Load GatewayCommunicator
        def gatewayCommClass = gcl.parseClass(new File("GatewayCommunicatorLib.groovy").text)
        
        // ---- Initialize Shim and Communicator ----
        def shim = hubitatShimClass.newInstance([
            gw: options.gw,
            euid: options.euid,
            timeout: options.timeout,
            unit: options.unit.toUpperCase(),
            debug: options.debug
        ])
        
        def communicator = gatewayCommClass.newInstance(shim)
        
        // ---- Command Dispatch ----
        try {
            switch (command) {
                case "test-ip":
                case "testip":
                    try {
                        communicator.testIpConnectivity()
                        println "✅ IP connectivity test PASSED"
                    } catch (Exception e) {
                        System.err.println "❌ IP connectivity test FAILED: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "test-euid":
                case "testeuid":
                    try {
                        communicator.testEuidCommunication()
                        println "✅ EUID communication test PASSED"
                    } catch (Exception e) {
                        System.err.println "❌ EUID communication test FAILED: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "list":
                case "devices":
                    try {
                        communicator.fetchAllDevices()
                        def devices = communicator.parseDeviceList()
                        
                        if (devices.isEmpty()) {
                            println "No devices found"
                            return
                        }
                        
                        println "Found ${devices.size()} device(s):"
                        println ""
                        devices.each { d ->
                            println "  ${d.type.toUpperCase()}: ${d.name} (ID: ${d.id})"
                            println "    Model: ${d.model}"
                            if (d.type == "thermostat") {
                                println "    Current Temp: ${d.currentTemperature}°${options.unit.toUpperCase()}"
                                println "    Target Temp:  ${d.targetTemperature}°${options.unit.toUpperCase()}"
                                println "    Mode: ${d.hvacMode}, Preset: ${d.presetMode}, Action: ${d.hvacAction}"
                                println "    Locked: ${d.isLocked}"
                            } else {
                                println "    State: ${d.state}"
                            }
                            println ""
                        }
                    } catch (Exception e) {
                        System.err.println "❌ Failed to list devices: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "info":
                    if (!options.device) {
                        System.err.println "Error: --device required for info command"
                        System.exit(1)
                    }
                    try {
                        communicator.fetchAllDevices()
                        def device = communicator.findDevice(options.device)
                        
                        if (!device) {
                            System.err.println "Device not found: ${options.device}"
                            System.exit(1)
                        }
                        
                        println JsonOutput.prettyPrint(JsonOutput.toJson(device))
                    } catch (Exception e) {
                        System.err.println "❌ Failed to get device info: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "settemp":
                case "set-temperature":
                    if (!options.device || commandArgs.size() < 1) {
                        System.err.println "Error: --device and temperature value required"
                        System.err.println "Usage: local2gateway --gw IP --euid EUID --device \"Name\" settemp <temperature>"
                        System.exit(1)
                    }
                    try {
                        communicator.fetchAllDevices()
                        def device = communicator.findDevice(options.device)
                        
                        if (!device) {
                            System.err.println "Device not found: ${options.device}"
                            System.exit(1)
                        }
                        
                        def result = communicator.sendCommand(device.id, "setTemp", [value: commandArgs[0] as Double])
                        println "✅ Command 'setTemp' sent to ${device.name} (${device.id})"
                    } catch (Exception e) {
                        System.err.println "❌ Command failed: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "off":
                case "turnoff":
                    if (!options.device) {
                        System.err.println "Error: --device required for off command"
                        System.exit(1)
                    }
                    try {
                        communicator.fetchAllDevices()
                        def device = communicator.findDevice(options.device)
                        
                        if (!device) {
                            System.err.println "Device not found: ${options.device}"
                            System.exit(1)
                        }
                        
                        def result = communicator.sendCommand(device.id, "Off", [:])
                        println "✅ Command 'Off' sent to ${device.name} (${device.id})"
                    } catch (Exception e) {
                        System.err.println "❌ Command failed: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "on":
                case "turnon":
                    if (!options.device) {
                        System.err.println "Error: --device required for on command"
                        System.exit(1)
                    }
                    try {
                        communicator.fetchAllDevices()
                        def device = communicator.findDevice(options.device)
                        
                        if (!device) {
                            System.err.println "Device not found: ${options.device}"
                            System.exit(1)
                        }
                        
                        def result = communicator.sendCommand(device.id, "On", [:])
                        println "✅ Command 'On' sent to ${device.name} (${device.id})"
                    } catch (Exception e) {
                        System.err.println "❌ Command failed: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "setpreset":
                case "preset":
                    if (!options.device || commandArgs.size() < 1) {
                        System.err.println "Error: --device and preset mode required"
                        System.err.println "Usage: local2gateway --gw IP --euid EUID --device \"Name\" preset <mode>"
                        System.err.println "Modes: follow_schedule, permanent_hold, temporary_hold, standby, away"
                        System.exit(1)
                    }
                    try {
                        communicator.fetchAllDevices()
                        def device = communicator.findDevice(options.device)
                        
                        if (!device) {
                            System.err.println "Device not found: ${options.device}"
                            System.exit(1)
                        }
                        
                        def result = communicator.sendCommand(device.id, "setPresetMode", [value: commandArgs[0]])
                        println "✅ Command 'setPresetMode' sent to ${device.name} (${device.id})"
                    } catch (Exception e) {
                        System.err.println "❌ Command failed: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "setthermostatlock":
                case "lock":
                    if (!options.device || commandArgs.size() < 1) {
                        System.err.println "Error: --device and lock state (true/false) required"
                        System.err.println "Usage: local2gateway --gw IP --euid EUID --device \"Name\" lock <true|false>"
                        System.exit(1)
                    }
                    def lockState = commandArgs[0].toLowerCase() == "true"
                    try {
                        communicator.fetchAllDevices()
                        def device = communicator.findDevice(options.device)
                        
                        if (!device) {
                            System.err.println "Device not found: ${options.device}"
                            System.exit(1)
                        }
                        
                        def result = communicator.sendCommand(device.id, "setThermostatLock", [value: lockState])
                        println "✅ Command 'setThermostatLock' sent to ${device.name} (${device.id})"
                    } catch (Exception e) {
                        System.err.println "❌ Command failed: ${e.message}"
                        if (options.debug) e.printStackTrace()
                        System.exit(1)
                    }
                    break
                    
                case "help":
                default:
                    System.err.println "Unknown command: $command"
                    printUsage()
                    System.exit(1)
            }
        } finally {
            shim.close()
        }
    }
    
    void printUsage() {
        println """Usage: local2gateway [options] <command> [args]

Options:
  --gw, --gateway <host>    Gateway hostname or IP address (required)
  --euid <euid>             Gateway EUID (16 hex characters) (required)
  --device <name>           Device name or ID for device-specific commands
  --timeout <seconds>       HTTP timeout in seconds (default: 10)
  --unit <C|F>              Temperature unit (default: C)
  --debug                   Enable debug logging
  -h, --help                Show this help

Commands:
  test-ip                   Test IP connectivity to gateway
  test-euid                 Test EUID/encryption communication
  list                      List all discovered devices
  info                      Get detailed info for a device (requires --device)
  settemp <temp>            Set temperature setpoint (requires --device)
  off                       Turn off device (requires --device)
  on                        Turn on device (requires --device)
  preset <mode>             Set preset mode (requires --device)
  lock <true|false>         Set thermostat lock (requires --device)

Examples:
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef test-ip
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef test-euid
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef list
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" info
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" settemp 24
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" off
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "Zone 1" on
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" preset permanent_hold
  local2gateway --gw 192.168.1.100 --euid 0123456789abcdef --device "First floor" lock true"""
    }
}