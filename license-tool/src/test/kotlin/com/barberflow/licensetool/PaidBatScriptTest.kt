package com.barberflow.licensetool

import com.barberflow.licensing.DeviceCode
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * O `Gerar-Codigo-Gas-em-Dia.bat`: forma do arquivo (CRLF, sem acento, `DisableDelayedExpansion`, só
 * código permanente, porque a venda é única) e, no Windows, o fluxo de verdade rodado por
 * `cmd.exe` contra um cofre falso (USERPROFILE temporário, área de transferência falsa).
 */
class PaidBatScriptTest {
    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    private val batFile: File = locateBat()
    private val device = DeviceCode.deviceIdFor("0123456789abcdef", "com.barberflow.app")
    private val deviceCode = DeviceCode.format(device)

    // ---------------------------------------------------------------- forma do arquivo

    @Test
    fun bat_isCrlfAsciiOnlyAndKeepsDelayedExpansionOff() {
        val bytes = batFile.readBytes()
        assertTrue("arquivo vazio", bytes.isNotEmpty())
        assertTrue("sem acento: só ASCII", bytes.all { it.toInt() in 0..127 })
        val text = String(bytes, Charsets.US_ASCII)
        assertFalse("nenhuma quebra de linha solta (LF sem CR)", Regex("(?<!\r)\n").containsMatchIn(text))
        assertFalse("nenhum CR solto", Regex("\r(?!\n)").containsMatchIn(text))
        assertTrue(text.contains("setlocal EnableExtensions DisableDelayedExpansion"))
        val isolatedVaultEcho = "setlocal EnableDelayedExpansion\r\necho Fica anotado em: !VAULT!\\registro.csv\r\nendlocal"
        assertEquals(
            "expansão atrasada só pode existir nos 2 blocos isolados do echo do registro",
            2,
            Regex("EnableDelayedExpansion", RegexOption.IGNORE_CASE).findAll(text).count(),
        )
        assertEquals(2, text.split(isolatedVaultEcho).size - 1)
        assertFalse(text.contains("echo Fica anotado em: %VAULT%"))
    }

    @Test
    fun bat_onlyMakesPermanentCodes() {
        val text = batText()
        for (gone in listOf("TIPO", "MESES", "--consultar", "--do-zero", "Mensal", "MENSAL", "Teste gratis", "teste --")) {
            assertFalse("a venda e unica: o .bat nao pode falar de '$gone'", text.contains(gone))
        }
        val calls = text.lines().filter { it.contains("com.barberflow.licensetool.MainKt") }
        assertEquals("uma chamada com nome de cliente e uma sem", 2, calls.size)
        assertTrue(calls.toString(), calls.all { it.contains("MainKt gerar \"%DEVICE_CODE%\"") })
        assertTrue(text.contains("echo   PRONTO! O codigo de ativacao foi COPIADO."))
    }

    // ---------------------------------------------------------------- o fluxo de verdade (só Windows)

    @Test
    fun run_generatesOnePermanentCodeAndRegistersTheCustomer() {
        val env = windowsEnv()
        val result = env.run(deviceCode, "Cliente de Teste")
        assertEquals(result.output, 0, result.exit)
        assertEquals("lifetime", claimsOf(result.token())["plan"])
        val row = env.registerRows().single()
        assertEquals("permanente", row[5])
        assertEquals("Cliente de Teste", row[1])
    }

    @Test
    fun run_worksWithoutCustomerName() {
        val env = windowsEnv()
        val result = env.run(deviceCode, "")
        assertEquals(result.output, 0, result.exit)
        assertEquals("lifetime", claimsOf(result.token())["plan"])
        assertEquals(1, env.registerRows().size)
    }

    @Test
    fun run_withoutOrWithWrongDeviceCodeGeneratesNothing() {
        val env = windowsEnv()
        val empty = env.run("")
        assertEquals(empty.output, 2, empty.exit)
        assertTrue(empty.output, empty.output.contains("Nao recebi nenhum codigo"))
        val wrong = env.run("codigo-errado", "")
        assertNotEquals(wrong.output, 0, wrong.exit)
        assertTrue(wrong.output, wrong.output.contains("Nenhum codigo de ativacao foi gerado"))
        assertFalse("nenhum codigo foi mostrado", empty.hasToken() || wrong.hasToken())
        assertTrue(env.registerRows().isEmpty())
    }

    // ---------------------------------------------------------------- apoio

    private fun batText(): String = String(batFile.readBytes(), Charsets.US_ASCII)

    private fun claimsOf(token: String): Map<String, Any?> =
        SimpleJson.parseObject(String(java.util.Base64.getUrlDecoder().decode(token.split('.')[1]), Charsets.UTF_8))

    private fun locateBat(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, "Gerar-Codigo-Gas-em-Dia.bat")
            if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("Gerar-Codigo-Gas-em-Dia.bat não encontrado a partir de ${System.getProperty("user.dir")}")
    }

    private class BatRun(val exit: Int, val output: String) {
        /** O código de ativação impresso na tela (a cópia para a área de transferência não existe no teste). */
        fun token(): String = output.lines().map { it.trim() }.single { it.startsWith(TrialRegisterReader.TOKEN_PREFIX) }

        fun hasToken(): Boolean = output.lines().any { it.trim().startsWith(TrialRegisterReader.TOKEN_PREFIX) }
    }

    /**
     * Cofre falso + cópia do .bat + jars da ferramenta. O PATH do teste NÃO tem o PowerShell, para a cópia à área de
     * transferência falhar e o .bat mostrar o código na tela (caminho `clip_fail`): assim o teste nunca mexe na área
     * de transferência de quem roda, e lê o código impresso.
     */
    private inner class WindowsEnv(val root: File) {
        val home = File(root, "home")
        val vaultDir = File(home, "Documents\\GasEmDia-Licencas")
        val lib = File(vaultDir, "bin\\lib")
        val work = File(root, "work")
        val registerFile = File(vaultDir, KeyVault.REGISTER_FILE)
        private val privateKeyAndKid = KeyVault(vaultDir).also { it.create("bf-venda-test") }.load()

        init {
            lib.mkdirs()
            work.mkdirs()
            batFile.copyTo(File(work, batFile.name))
            packClasspathInto(lib)
        }

        /**
         * Roda o .bat e responde UMA pergunta por vez, só depois de ver o texto dela na tela. Não dá para
         * mandar tudo de uma vez: o `set /p` do cmd lê o bloco inteiro do cano e joga fora as linhas seguintes.
         */
        fun run(vararg answers: String): BatRun {
            val builder = ProcessBuilder("cmd.exe", "/c", File(work, batFile.name).absolutePath)
                .directory(work)
                .redirectErrorStream(true)
            val e = builder.environment()
            e["USERPROFILE"] = home.absolutePath
            e["JAVA_HOME"] = System.getProperty("java.home")
            val systemRoot = System.getenv("SystemRoot") ?: "C:\\Windows"
            e["PATH"] = "$systemRoot\\System32;$systemRoot" // sem WindowsPowerShell: a cópia para a área de transferência falha
            val process = builder.start()
            val text = StringBuffer()
            val reader = Thread {
                val input = process.inputStream
                while (true) {
                    val b = input.read()
                    if (b < 0) break
                    text.append(b.toChar())
                }
            }.apply { isDaemon = true; start() }

            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(150)
            fun timedOut(): Boolean = System.nanoTime() > deadline
            fun promptShown(since: Int): Boolean {
                val fresh = text.substring(since)
                return fresh.endsWith("Enter: ") || fresh.endsWith("Enter): ")
            }
            // O `pause` do fim ("Pressione qualquer tecla..." / "Press any key...") quer uma tecla, não uma resposta:
            // quando ele aparece o .bat já acabou de perguntar, e as respostas que sobraram não servem mais.
            fun pauseShown(): Boolean = Regex("(Pressione qualquer tecla|Press any key)").containsMatchIn(text)
            var mark = 0
            try {
                for (answer in answers) {
                    while (!promptShown(mark) && !pauseShown() && process.isAlive && !timedOut()) Thread.sleep(20)
                    if (pauseShown() || !process.isAlive || timedOut()) break
                    process.outputStream.write((answer + "\r\n").toByteArray(Charsets.US_ASCII))
                    process.outputStream.flush()
                    mark = text.length
                }
            } catch (_: java.io.IOException) {
                // O .bat já terminou e fechou o cano: as respostas que sobraram não eram mais necessárias.
            }
            runCatching { process.outputStream.close() }
            if (!process.waitFor(150, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                reader.join(5_000)
                error("o .bat travou; saída até aqui:\n$text")
            }
            reader.join(5_000)
            return BatRun(process.exitValue(), text.toString())
        }

        fun registerRows(): List<List<String>> {
            if (!registerFile.isFile) return emptyList()
            return registerFile.readText(Charsets.UTF_8).removePrefix("\uFEFF").lines().drop(1).filter { it.isNotBlank() }
                .map { it.split(',') }
        }
    }

    private fun windowsEnv(): WindowsEnv {
        Assume.assumeTrue("o fluxo do .bat só roda no Windows", System.getProperty("os.name").startsWith("Windows"))
        return WindowsEnv(File(tempFolder.root, "env-${UUID.randomUUID()}"))
    }

    /** Copia os jars do classpath do teste e empacota as pastas de classes, para o `-cp "lib\*"` do .bat achar tudo. */
    private fun packClasspathInto(lib: File) {
        var index = 0
        for (entry in System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }) {
            val source = File(entry)
            if (source.isFile && source.name.endsWith(".jar")) {
                source.copyTo(File(lib, "${index++}-${source.name}"), overwrite = true)
            } else if (source.isDirectory) {
                val name = if (File(source, "com/barberflow/licensetool/MainKt.class").isFile) "license-tool.jar" else "${index++}-classes.jar"
                JarOutputStream(File(lib, name).outputStream().buffered()).use { jar ->
                    source.walkTopDown().filter { it.isFile }.forEach { file ->
                        jar.putNextEntry(JarEntry(file.relativeTo(source).path.replace('\\', '/')))
                        file.inputStream().use { it.copyTo(jar) }
                        jar.closeEntry()
                    }
                }
            }
        }
        check(File(lib, "license-tool.jar").isFile) { "não achei as classes do gerador no classpath do teste" }
    }
}
