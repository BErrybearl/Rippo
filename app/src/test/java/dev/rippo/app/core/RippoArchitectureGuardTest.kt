package dev.rippo.app.core

import dev.rippo.app.domain.filter.BackupCodec
import dev.rippo.app.domain.model.BackupEnvelope
import dev.rippo.app.domain.model.BottomTab
import dev.rippo.app.domain.model.DensityMode
import dev.rippo.app.domain.model.RippoPreferencesState
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.zip.ZipFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RippoArchitectureGuardTest {

    @Test
    fun backupDefaultsUseSchemaVersionOneAndRippoAppName() {
        val exported = BackupCodec().export(
            BackupEnvelope(exportedAt = "2026-01-01T00:00:00Z")
        )
        val json = Json.parseToJsonElement(exported).jsonObject

        assertEquals(1, json.getValue("schemaVersion").jsonPrimitive.int)
        assertEquals("Rippo", json.getValue("app").jsonPrimitive.content)
    }

    @Test
    fun preferencesDefaultToCompactDensityAndThreeBottomTabs() {
        val defaults = RippoPreferencesState()

        assertEquals(DensityMode.COMPACT, defaults.densityMode)
        // W5C-2：默认 3-Tab 为 首页 / 分组 / 消息（发现、我的默认关闭为可选栏位）。
        assertEquals(
            listOf(
                BottomTab.HOME,
                BottomTab.GROUPS,
                BottomTab.MESSAGE
            ),
            defaults.visibleTabs
        )
        assertEquals(BottomTab.HOME, defaults.startupTab)
    }

    @Test
    fun testClasspathDoesNotContainForbiddenHeavyLibraryPackages() {
        val classPath = System.getProperty("java.class.path").orEmpty()
        val roots = collectClasspathRoots(classPath)
        assertTrue("No readable test classpath entries were found", roots.isNotEmpty())

        val matches = mutableListOf<String>()
        var inspectedRoots = 0
        for (root in roots) {
            if (!Files.exists(root)) continue

            if (Files.isDirectory(root)) {
                inspectedRoots++
                collectDirectoryMatches(root, matches)
            } else {
                val fileName = root.fileName.toString().lowercase()
                if (fileName.endsWith(".jar") || fileName.endsWith(".zip") || fileName.endsWith(".aar")) {
                    inspectedRoots++
                    collectArchiveMatches(root, matches)
                }
            }
        }

        assertTrue("No existing test classpath entries were inspected", inspectedRoots > 0)
        assertTrue(
            "Forbidden heavy library packages found on test classpath: ${matches.distinct()}",
            matches.isEmpty()
        )
    }

    private fun collectClasspathRoots(classPath: String): Set<Path> {
        val roots = linkedSetOf<Path>()

        fun addPath(rawPath: String) {
            if (rawPath.isBlank()) return
            val path = runCatching { Paths.get(rawPath).toAbsolutePath().normalize() }.getOrNull()
                ?: return
            roots.add(path)
        }

        for (entry in classPath.split(File.pathSeparatorChar)) {
            addPath(entry)
        }

        fun addClassLoaderUrls(start: ClassLoader?) {
            var current = start
            while (current != null) {
                if (current is URLClassLoader) {
                    for (url in current.getURLs()) {
                        if (url.protocol == "file") {
                            runCatching { Paths.get(url.toURI()) }.getOrNull()?.let { path ->
                                roots.add(path.toAbsolutePath().normalize())
                            }
                        }
                    }
                }
                current = current.parent
            }
        }

        addClassLoaderUrls(Thread.currentThread().contextClassLoader)
        addClassLoaderUrls(RippoArchitectureGuardTest::class.java.classLoader)

        return roots
    }

    private fun collectDirectoryMatches(directory: Path, matches: MutableList<String>) {
        val paths = Files.walk(directory)
        try {
            val iterator = paths.iterator()
            while (iterator.hasNext()) {
                val file = iterator.next()
                if (!Files.isRegularFile(file)) continue

                val relativeName = directory.relativize(file)
                    .toString()
                    .replace(File.separatorChar, '/')
                forbiddenPackageIn(relativeName)?.let { packageName ->
                    matches += "${directory.fileName}/$relativeName contains $packageName"
                }
            }
        } finally {
            paths.close()
        }
    }

    private fun collectArchiveMatches(archive: Path, matches: MutableList<String>) {
        ZipFile(archive.toFile()).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entryName = entries.nextElement().name
                forbiddenPackageIn(entryName)?.let { packageName ->
                    matches += "${archive.fileName}!/$entryName contains $packageName"
                }
            }
        }
    }

    private fun forbiddenPackageIn(entryName: String): String? {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        return FORBIDDEN_HEAVY_LIBRARY_PACKAGES.firstOrNull { packageName ->
            val packagePath = packageName.replace('.', '/')
            normalized == packagePath ||
                normalized.startsWith("$packagePath/") ||
                normalized.contains("/$packagePath/") ||
                normalized.endsWith("/$packagePath")
        }
    }

    private companion object {
        val FORBIDDEN_HEAVY_LIBRARY_PACKAGES = listOf(
            "io.flutter",
            "com.arthenica.ffmpegkit",
            "is.xyz.mpv"
        )
    }
}
