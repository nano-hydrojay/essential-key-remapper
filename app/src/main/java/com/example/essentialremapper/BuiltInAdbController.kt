package com.example.essentialremapper

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.Executors

data class StockEssentialStatus(
	val installedCount: Int,
	val enabledCount: Int
) {
	val isStockActive: Boolean get() = enabledCount > 0
}

private class LocalAdbManager(context: Context) : AbsAdbConnectionManager() {

	private val privateKey: PrivateKey
	private val certificate: Certificate

	init {
		setApi(Build.VERSION.SDK_INT)

		val keyFile = File(context.filesDir, "adb_private.pk8")
		val certFile = File(context.filesDir, "adb_cert.der")

		if (keyFile.exists() && certFile.exists()) {
			val keyBytes = keyFile.readBytes()
			val kf = KeyFactory.getInstance("RSA")
			privateKey = kf.generatePrivate(PKCS8EncodedKeySpec(keyBytes))

			val cf = CertificateFactory.getInstance("X.509")
			certificate = certFile.inputStream().use { cf.generateCertificate(it) }
		} else {
			val kpg = KeyPairGenerator.getInstance("RSA")
			kpg.initialize(2048, SecureRandom())
			val keyPair = kpg.generateKeyPair()

			val subject = X500Name("CN=EssentialKeyRemapper")
			val now = System.currentTimeMillis()
			val notBefore = Date(now - 86_400_000L)
			val notAfter = Date(now + 10L * 365L * 86_400_000L)
			val serial = BigInteger(64, SecureRandom()).abs()

			val builder = JcaX509v3CertificateBuilder(
				subject,
				serial,
				notBefore,
				notAfter,
				subject,
				keyPair.public
			)
			val signer = JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private)
			val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

			keyFile.writeBytes(keyPair.private.encoded)
			certFile.writeBytes(cert.encoded)

			privateKey = keyPair.private
			certificate = cert
		}
	}

	override fun getPrivateKey(): PrivateKey = privateKey

	override fun getCertificate(): Certificate = certificate

	override fun getDeviceName(): String = "EssentialKeyRemapper"
}

object BuiltInAdbController {

	private val essentialPackages = listOf(
		"com.nothing.ntessentialspace",
		"com.nothing.ntessentialrecorder",
		"com.nothing.essentialapps",
		"com.nothing.essentialintelligence"
	)

	private val executor = Executors.newSingleThreadExecutor()
	private val mainHandler = Handler(Looper.getMainLooper())

	@Volatile
	private var managerInstance: LocalAdbManager? = null

	private fun getManager(context: Context): LocalAdbManager {
		return managerInstance ?: synchronized(this) {
			managerInstance ?: LocalAdbManager(context.applicationContext).also {
				managerInstance = it
			}
		}
	}

	@Suppress("DEPRECATION")
	fun inspectStockStatus(context: Context): StockEssentialStatus {
		val pm = context.packageManager
		var installed = 0
		var enabled = 0

		for (pkg in essentialPackages) {
			try {
				val info = pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS)
				installed++
				if (info.enabled) enabled++
			} catch (_: PackageManager.NameNotFoundException) {
				// Not present on this firmware
			}
		}
		return StockEssentialStatus(installedCount = installed, enabledCount = enabled)
	}

	/**
	 * Pairs (if pairingPort & pairingCode are provided), connects to localhost ADB,
	 * and disables or restores Nothing's stock Essential packages in one shot.
	 */
	fun applyStockEssentialState(
		context: Context,
		enable: Boolean,
		pairingPort: Int?,
		pairingCode: String?,
		connectPort: Int?,
		onComplete: (success: Boolean, message: String) -> Unit
	) {
		val targets = getInstalledEssentialPackages(context)
		if (targets.isEmpty()) {
			onComplete(false, "NO NOTHING ESSENTIAL PACKAGES FOUND")
			return
		}

		executor.execute {
			val appCtx = context.applicationContext
			try {
				val manager = getManager(appCtx)

				// Step 1: Pair if the user supplied pairing info
				if (pairingPort != null && !pairingCode.isNullOrBlank()) {
					val paired = manager.pair("127.0.0.1", pairingPort, pairingCode.trim())
					if (!paired) {
						postResult(onComplete, false, "PAIRING FAILED // CHECK PORT & 6-DIGIT CODE")
						return@execute
					}
				}

				// Step 2: Connect using explicit port or automatic mDNS discovery
				val connected = if (connectPort != null) {
					manager.connect("127.0.0.1", connectPort)
				} else {
					manager.autoConnect(appCtx, 5000)
				}

				if (!connected) {
					postResult(
						onComplete,
						false,
						"CONNECT FAILED // KEEP WIRELESS DEBUGGING ON OR ENTER CONNECT PORT"
					)
					return@execute
				}

				// Step 3: Run pm commands over interactive shell: stream
				val stream = manager.openStream("shell:")
				val output = StringBuilder()
				stream.use { s ->
					val out = s.openOutputStream()
					val cmds = buildString {
						for (pkg in targets) {
							if (enable) {
								append("pm enable --user 0 ").append(pkg).append('\n')
							} else {
								append("pm disable-user --user 0 ").append(pkg).append('\n')
							}
						}
						append("exit\n")
					}
					out.write(cmds.toByteArray(StandardCharsets.UTF_8))
					out.flush()

					BufferedReader(InputStreamReader(s.openInputStream())).use { reader ->
						var line: String?
						while (reader.readLine().also { line = it } != null) {
							output.appendLine(line)
						}
					}
				}

				runCatching { manager.disconnect() }

				val outText = output.toString()
				if (outText.contains("Exception", ignoreCase = true) ||
					outText.contains("Error", ignoreCase = true)
				) {
					postResult(onComplete, false, "SHELL ERROR: ${outText.take(90).uppercase()}")
				} else {
					val msg = if (enable) {
						"STOCK ESSENTIAL RESTORED"
					} else {
						"STOCK ESSENTIAL DISABLED // SAFE TO TURN OFF WIRELESS DEBUG"
					}
					postResult(onComplete, true, msg)
				}
			} catch (e: Throwable) {
				val reason = (e.message ?: e.javaClass.simpleName).uppercase()
				postResult(onComplete, false, "ADB ERROR: ${reason.take(90)}")
			}
		}
	}

	private fun postResult(
		callback: (Boolean, String) -> Unit,
		success: Boolean,
		message: String
	) {
		mainHandler.post { callback(success, message) }
	}

	@Suppress("DEPRECATION")
	private fun getInstalledEssentialPackages(context: Context): List<String> {
		val pm = context.packageManager
		return essentialPackages.filter { pkg ->
			try {
				pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS)
				true
			} catch (_: PackageManager.NameNotFoundException) {
				false
			}
		}
	}
}
