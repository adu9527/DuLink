package com.dulink.core.commands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandTemplateCodecTest {
    @Test
    fun csvWithHeaderAndQuotedRemark() {
        val result = CommandTemplateCodec.decode(
            "commands.csv",
            "\uFEFF备注,命令\n\"查询,电量\",55 AA CC 05 00 00 55\n重启,0x01 02\n",
        )
        assertEquals(BulkFormat.CSV, result.format)
        assertEquals(2, result.commands.size)
        assertEquals("查询,电量", result.commands[0].remark)
        assertEquals("55 AA CC 05 00 00 55", result.commands[0].command)
        assertEquals("01 02", result.commands[1].command)
    }

    @Test
    fun csvWithoutHeader() {
        val result = CommandTemplateCodec.decode("x.csv", "查询电量,55AACC05000055\n")
        assertEquals(1, result.commands.size)
        assertEquals("55 AA CC 05 00 00 55", result.commands[0].command)
    }

    @Test
    fun jsonArray() {
        val result = CommandTemplateCodec.decode(
            "x.json",
            """[{"remark":"查询电量","command":"55 AA"},{"备注":"重启","命令":"01 02"}]""",
        )
        assertEquals(BulkFormat.JSON, result.format)
        assertEquals(2, result.commands.size)
        assertEquals("重启", result.commands[1].remark)
    }

    @Test
    fun jsonObjectWithCommandsAndInstruction() {
        val result = CommandTemplateCodec.decode(
            "x.json",
            """{"说明":"填写说明","commands":[{"remark":"A","command":"AA BB"}]}""",
        )
        assertEquals(1, result.commands.size)
        assertEquals("AA BB", result.commands[0].command)
    }

    @Test
    fun contentWinsOverExtension() {
        val result = CommandTemplateCodec.decode("misleading.json", "备注,命令\nA,AA\n")
        assertEquals(BulkFormat.CSV, result.format)
        assertEquals(1, result.commands.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsThreeColumns() {
        CommandTemplateCodec.decode("x.csv", "备注,命令,多余\nA,AA,BB\n")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidHex() {
        CommandTemplateCodec.decode("x.csv", "备注,命令\nA,GG\n")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingRemark() {
        CommandTemplateCodec.decode("x.csv", "备注,命令\n,AA\n")
    }

    @Test
    fun toCommandSetIsValidAndGeneric() {
        val set = CommandTemplateCodec.toCommandSet("测试导入", listOf(BulkCommand("A", "AA BB")))
        assertEquals("dulink.commandset/1", set.schema)
        assertEquals("测试导入", set.name)
        assertEquals(null, set.transportScope)
        assertEquals("HEX", set.commands.single().encoding)
        assertTrue(set.id.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        CommandCodec.validate(set)
    }

    @Test
    fun templatesRoundTrip() {
        val csv = CommandTemplateCodec.templateCsv()
        val fromCsv = CommandTemplateCodec.decode("template.csv", csv)
        assertEquals(1, fromCsv.commands.size)
        assertEquals("查询电量百分比", fromCsv.commands[0].remark)

        val json = CommandTemplateCodec.templateJson()
        val fromJson = CommandTemplateCodec.decode("template.json", json)
        assertEquals(1, fromJson.commands.size)
        assertEquals("55 AA CC 05 00 00 55", fromJson.commands[0].command)
        assertTrue(json.contains("说明"))
    }
}
