/* Salus Common Library 
*
*  Shared functionality for Salus Hubitat integration. 
*
*  Inspired by the kasaCommon library in the Kasa Hubitat integration. 
*
*  Based on work from: 
*  - Home Assistant Salus iT600 Integration https://github.com/custom-components/salus 
*  - CoCoHue - Hue Bridge Integration for Hubitat https://github.com/HubitatCommunity/CoCoHue 
*  - BlubButtons Hubitat Integration 
*  - Kasa Hubitat Integration
*/ 

/* Id: ab7aae2 */
/* Date: 2026-12-05 19:50:38 */

import groovy.transform.Field
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import javax.crypto.spec.IvParameterSpec

// =============================================================================
// Version Numbers - Maintained manually or by release script
// =============================================================================
// COMPONENT_VERSION: Increment when THIS FILE changes (per-source-code version)
// PACKAGE_VERSION: Increment on ANY git push (overall release version)
@Field static final String SALUSCOMMON_COMPONENT_NAME = "Salus_Common library"
@Field static final String SALUSCOMMON_COMPONENT_VERSION = "0.1.1"
@Field static final String SALUSCOMMON_PACKAGE_VERSION = "0.1.1"
@Field static final String SALUSCOMMON_BUILD_VERSION = "Salus_Common library version ${SALUSCOMMON_COMPONENT_VERSION} (package ${SALUSCOMMON_PACKAGE_VERSION})"

// For hubitat-deploy version parsing
def appVersion() { return "0.1.1" }

library (
    author: "rmsppu@github.com",
    category: "Utilities",
    description: "Common constants and utility functions for Salus devices",
    name: "SalusCommon",
    namespace: "Salus_for_Hubitat",
    version: "0.1.1",
    appVersion: "0.1.1",
    importUrl: "https://raw.githubusercontent.com/rmsppu/hubitat_salus/main/libs/SalusCommon.groovy"
)

// =============================================================================
// Salus Device Models
// =============================================================================
@Field static final String MODEL_AWRT10RF = "AWRT10RF"
@Field static final String MODEL_AS20WRF = "AS20WRF"
@Field static final String MODEL_AKL04P = "AKL04P"

// =============================================================================
// Salus Device Types
// =============================================================================
@Field static final String DEVICE_TYPE_THERMOSTAT = "climate"
@Field static final String DEVICE_TYPE_SWITCH = "switch"
@Field static final String DEVICE_TYPE_BINARY_SENSOR = "binary_sensor"
@Field static final String DEVICE_TYPE_COVER = "cover"
@Field static final String DEVICE_TYPE_SENSOR = "sensor"
@Field static final String DEVICE_TYPE_LOCK = "lock"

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
// Temperature Conversion Utilities
// =============================================================================

/**
 * Convert Celsius to Fahrenheit.
 */
static double celsiusToFahrenheit(double c) {
    return (c * 9/5) + 32
}

/**
 * Convert Fahrenheit to Celsius.
 */
static double fahrenheitToCelsius(double f) {
    return (f - 32) * 5/9
}

/**
 * Convert temperature to user's preferred unit.
 * @param celsius Temperature in Celsius
 * @param temperatureUnit "C" for Celsius, "F" for Fahrenheit
 */
static double convertToPreferredUnit(double celsius, String temperatureUnit) {
    if (temperatureUnit == "F") {
        return celsiusToFahrenheit(celsius)
    }
    return celsius
}

/**
 * Convert from user's preferred unit to Celsius (for gateway communication).
 * @param value Temperature in user's preferred unit
 * @param temperatureUnit "C" for Celsius, "F" for Fahrenheit
 */
static double convertFromPreferredUnit(double value, String temperatureUnit) {
    if (temperatureUnit == "F") {
        return fahrenheitToCelsius(value)
    }
    return value
}

/**
 * Calculate temperature in Celsius from raw value if needed.
 */
static Number normalizeTemperature(Number temp) {
    return temp  // Assuming Salus already provides Celsius
}

// =============================================================================
// AES-256-CBC Encryption Utilities
// =============================================================================
// The scheme below (fixed IV, MD5-derived key from "Salus-{euid}", PKCS7 padding)
// is dictated by the legacy UGE600/UG800 gateway firmware and is reproduced here
// for interoperability only. It is NOT a design choice and MUST NOT be "hardened".

@Field static final byte[] IV = [
    0x88, 0xA6, 0xB0, 0x79, 0x5D, 0x85, 0xDB, 0xFC,
    0xE6, 0xE0, 0xB3, 0xE9, 0xA6, 0x29, 0x65, 0x4B
] as byte[]

/**
 * Generate the AES-256 encryption key from EUID.
 * Key = MD5("Salus-{euid.lower()}") + 16 zero bytes (32 bytes total)
 */
static byte[] generateEncryptionKey(String euid) {
    MessageDigest md = MessageDigest.getInstance("MD5")
    byte[] keyMaterial = md.digest("Salus-${euid.toLowerCase()}".getBytes())
    byte[] key = new byte[32]
    
    // Copy first 16 bytes from keyMaterial (MD5 output)
    for (int i = 0; i < 16; i++) {
        key[i] = keyMaterial[i]
    }
    // Remaining 16 bytes are already zero (default for new byte[32])
    
    return key
}

/**
 * Generate the AES-128 encryption key from EUID (fallback for some gateway firmware).
 * Key = MD5("Salus-{euid.lower()}") (16 bytes total)
 */
static byte[] generateEncryptionKey128(String euid) {
    MessageDigest md = MessageDigest.getInstance("MD5")
    return md.digest("Salus-${euid.toLowerCase()}".getBytes())
}

/**
 * Encrypt a JSON payload using AES-256-CBC with PKCS7 padding.
 */
static byte[] encryptPayload(String jsonPayload, String euid) {
    byte[] key = generateEncryptionKey(euid)
    Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(IV))
    return cipher.doFinal(jsonPayload.getBytes("UTF-8"))
}

/**
 * Decrypt a response from the Salus gateway.
 * Tries AES-256-CBC first, falls back to AES-128-CBC for some gateway firmware.
 * Strips any non-block-aligned trailer and decrypts the response.
 */
static String decryptPayload(byte[] ciphertext, String euid) {
    // Try AES-256-CBC first (legacy UGE600/older UG800)
    try {
        byte[] key = generateEncryptionKey(euid)
        log.debug "Trying AES-256-CBC with key (first 16 bytes hex): ${key[0..15].collect { String.format('%02x', it) }.join(' ')}"
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(IV))
        
        // Strip any non-block-aligned trailer
        int remainder = ciphertext.length % 16
        if (remainder > 0) {
            ciphertext = ciphertext[0..(ciphertext.length - remainder - 1)]
        }
        
        byte[] decrypted = cipher.doFinal(ciphertext)
        return new String(decrypted, "UTF-8")
    } catch (Exception e256) {
        log.debug "AES-256-CBC failed: ${e256.message}"
        // Fall back to AES-128-CBC (intermediate firmware variant)
        try {
            byte[] key = generateEncryptionKey128(euid)
            log.debug "Trying AES-128-CBC with key (hex): ${key.collect { String.format('%02x', it) }.join(' ')}"
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(IV))
            
            // Strip any non-block-aligned trailer
            int remainder = ciphertext.length % 16
            if (remainder > 0) {
                ciphertext = ciphertext[0..(ciphertext.length - remainder - 1)]
            }
            
            byte[] decrypted = cipher.doFinal(ciphertext)
            return new String(decrypted, "UTF-8")
        } catch (Exception e128) {
            log.debug "AES-128-CBC failed: ${e128.message}"
            throw new Exception("Decryption failed with both AES-256-CBC and AES-128-CBC: ${e128.message}")
        }
    }
}

// =============================================================================
// Validation Utilities
// =============================================================================

/**
 * Validate if a thermostat preset is supported.
 */
static Boolean isValidThermostatPreset(String preset) {
    return THERMOSTAT_PRESETS.contains(preset?.toLowerCase().trim())
}

/**
 * Validate if a thermostat mode is supported.
 */
static Boolean isValidThermostatMode(String mode) {
    return THERMOSTAT_MODES.contains(mode?.toLowerCase().trim())
}

/**
 * Validate if a thermostat fan mode is supported.
 */
static Boolean isValidThermostatFanMode(String mode) {
    return THERMOSTAT_FAN_MODES.contains(mode?.toLowerCase().trim())
}

// =============================================================================
// Mode Conversion Utilities
// =============================================================================

/**
 * Convert Salus HVAC mode to Hubitat thermostat mode.
 */
static String salusToHubitatThermostatMode(String salusMode) {
    switch (salusMode?.toLowerCase()) {
        case "off":
            return "off"
        case "heat":
            return "heat"
        case "cool":
            return "cool"  // Not used for radiator heating but kept for completeness
        case "auto":
            return "auto"  // Not used for radiator heating but kept for completeness
        default:
            return "off"
    }
}

/**
 * Convert Hubitat thermostat mode to Salus HVAC mode.
 */
static String hubitatToSalusThermostatMode(String hubitatMode) {
    switch (hubitatMode?.toLowerCase()) {
        case "off":
            return "off"
        case "heat":
            return "heat"
        case "cool":
            return "cool"  // Not used for radiator heating
        case "auto":
            return "auto"  // Not used for radiator heating
        default:
            return "off"
    }
}

/**
 * Convert Salus preset mode to Hubitat preset mode.
 */
static String salusToHubitatPresetMode(String salusPreset) {
    // Salus and Hubitat preset modes are similar enough to use directly
    return salusPreset?.toLowerCase().trim()
}

/**
 * Convert Hubitat preset mode to Salus preset mode.
 */
static String hubitatToSalusPresetMode(String hubitatPreset) {
    // Hubitat and Salus preset modes are similar enough to use directly
    return hubitatPreset?.toLowerCase().trim()
}

// =============================================================================
// String Utilities
// =============================================================================

/**
 * Safe string truncation.
 */
static String truncate(String input, Integer maxLength) {
    if (!input) return null
    if (input.length() <= maxLength) return input
    return input.substring(0, maxLength) + "..."
}

/**
 * Check if a string is null or empty.
 */
static Boolean isBlank(String str) {
    return !str || str.trim() == ""
}

/**
 * Non-null safe version of isBlank.
 */
static Boolean isNotBlank(String str) {
    return !isBlank(str)
}
