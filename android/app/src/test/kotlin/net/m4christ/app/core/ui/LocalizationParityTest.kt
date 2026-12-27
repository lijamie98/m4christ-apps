package net.m4christ.app.core.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Automated L10N-02 check from docs/UI_TEST_PLAN.md:
 * Verifies 100% key parity, non-blank values, default zh-CN consistency, and format placeholder
 * parity across values/strings.xml, values-zh-rCN/strings.xml, and values-zh-rTW/strings.xml.
 */
class LocalizationParityTest {

  private val placeholderRegex = Regex("""%(\d+\$)?[sdfoxegcbh]|%%""")

  @Test
  fun allChineseStringResourceFilesHaveExactKeyAndPlaceholderParity() {
    val resDir = resolveResDir()
    val defaultStrings = parseStringsXml(File(resDir, "values/strings.xml"))
    val zhCnStrings = parseStringsXml(File(resDir, "values-zh-rCN/strings.xml"))
    val zhTwStrings = parseStringsXml(File(resDir, "values-zh-rTW/strings.xml"))

    assertTrue("values/strings.xml must not be empty", defaultStrings.isNotEmpty())

    // 1. Exact key set parity
    assertEquals(
      "values/strings.xml and values-zh-rCN/strings.xml keys must match",
      defaultStrings.keys,
      zhCnStrings.keys
    )
    assertEquals(
      "values/strings.xml and values-zh-rTW/strings.xml keys must match",
      defaultStrings.keys,
      zhTwStrings.keys
    )

    // 2. Simplified Chinese default (values/) and explicit zh-rCN must stay identical
    defaultStrings.forEach { (key, defaultVal) ->
      assertTrue("Default string '$key' must not be blank", defaultVal.isNotBlank())
      assertEquals(
        "Simplified Chinese value mismatch between values/ and values-zh-rCN/ for '$key'",
        defaultVal,
        zhCnStrings[key]
      )
    }

    // 3. Traditional Chinese (zh-rTW) must be non-blank and preserve identical format placeholders
    defaultStrings.forEach { (key, defaultVal) ->
      val twVal = zhTwStrings.getValue(key)
      assertTrue("Traditional Chinese string '$key' must not be blank", twVal.isNotBlank())

      val defaultPlaceholders = placeholderRegex.findAll(defaultVal).map { it.value }.toList()
      val twPlaceholders = placeholderRegex.findAll(twVal).map { it.value }.toList()
      assertEquals(
        "Format placeholders mismatch for key '$key' between zh-CN and zh-TW",
        defaultPlaceholders,
        twPlaceholders
      )
    }
  }

  private fun resolveResDir(): File {
    val candidates = listOf(
      File("src/main/res"),
      File("app/src/main/res"),
      File("android/app/src/main/res")
    )
    return candidates.firstOrNull { File(it, "values/strings.xml").exists() }
      ?: error("Unable to locate app/src/main/res directory from ${File(".").absolutePath}")
  }

  private fun parseStringsXml(file: File): Map<String, String> {
    assertTrue("Expected strings file at ${file.path}", file.exists())
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
    val nodes = doc.getElementsByTagName("string")
    val result = linkedMapOf<String, String>()
    for (i in 0 until nodes.length) {
      val element = nodes.item(i) as Element
      val name = element.getAttribute("name")
      result[name] = element.textContent
    }
    return result
  }
}
