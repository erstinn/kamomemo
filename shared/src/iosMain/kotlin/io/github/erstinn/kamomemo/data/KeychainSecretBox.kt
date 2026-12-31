package io.github.erstinn.kamomemo.data

import io.github.erstinn.kamomemo.core.vocab.toByteArray
import io.github.erstinn.kamomemo.ocr.toNSData
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSUUID
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleWhenUnlockedThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * The iPhone's Keychain, which is encrypted and here also tied to this phone. It keeps the secret
 * itself, so the text for the settings is only the name to find it by.
 */
@OptIn(ExperimentalForeignApi::class)
class KeychainSecretBox : SecretBox {

    override fun encrypt(plain: ByteArray): String {
        // Only the newest key is ever used.
        query { SecItemDelete(it) }
        val name = NSUUID().UUIDString
        val status = query(name) { item ->
            item.put(kSecAttrAccessible, kSecAttrAccessibleWhenUnlockedThisDeviceOnly)
            item.putObject(kSecValueData, plain.toNSData())
            SecItemAdd(item, null)
        }
        check(status == errSecSuccess) { "The Keychain did not take the key ($status)" }
        return name
    }

    override fun decrypt(encrypted: String): ByteArray? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = query(encrypted) { item ->
            item.put(kSecReturnData, kCFBooleanTrue)
            SecItemCopyMatching(item, result.ptr)
        }
        if (status == errSecSuccess) (CFBridgingRelease(result.value) as NSData).toByteArray() else null
    }

    private fun <T> query(name: String? = null, use: (CFMutableDictionaryRef) -> T): T {
        val item = checkNotNull(
            CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr),
        )
        try {
            item.put(kSecClass, kSecClassGenericPassword)
            item.putObject(kSecAttrService, "kamomemo-ssh")
            if (name != null) item.putObject(kSecAttrAccount, name)
            return use(item)
        } finally {
            CFRelease(item)
        }
    }

    private fun CFMutableDictionaryRef.put(key: CFStringRef?, value: CFTypeRef?) = CFDictionaryAddValue(this, key, value)

    private fun CFMutableDictionaryRef.putObject(key: CFStringRef?, value: Any) {
        val reference = CFBridgingRetain(value)
        put(key, reference)
        CFRelease(reference)
    }
}
