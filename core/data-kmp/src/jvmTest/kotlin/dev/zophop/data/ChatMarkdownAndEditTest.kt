package dev.zophop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMarkdownAndEditTest {
    @Test
    fun parse_supportsInlineStylesAndPreservesSnakeCase() {
        val parsed = ChatMarkdownParser.parse("Hello **bold** _italic_ ~~gone~~ my_var_name")
        assertTrue(parsed.hasMarkdown)
        assertEquals("Hello bold italic gone my_var_name", parsed.displayText)
        assertTrue(parsed.spans.any { it.style == ChatMarkdownStyle.BOLD && parsed.displayText.substring(it.start, it.end) == "bold" })
        assertTrue(parsed.spans.any { it.style == ChatMarkdownStyle.ITALIC && parsed.displayText.substring(it.start, it.end) == "italic" })
        assertTrue(
            parsed.spans.any { it.style == ChatMarkdownStyle.STRIKETHROUGH && parsed.displayText.substring(it.start, it.end) == "gone" },
        )
    }

    @Test
    fun parse_keepsCodeVerbatimAndMapsUrlOffsets() {
        val raw = "See **note** `**not_bold**` https://example.com/a_b"
        val parsed = ChatMarkdownParser.parse(raw)
        assertTrue(parsed.displayText.contains("**not_bold**"))
        val rawUrlStart = raw.indexOf("https://")
        val rawUrlEnd = rawUrlStart + "https://example.com/a_b".length
        val mappedStart = parsed.origToDisplay[rawUrlStart]
        val mappedEnd = parsed.origToDisplay[rawUrlEnd]
        assertEquals("https://example.com/a_b", parsed.displayText.substring(mappedStart, mappedEnd))
    }

    @Test
    fun parse_supportsQuoteListAndCodeBlock() {
        val raw = "> quoted **text**\n- item one\n```\nval x = _y_\n```"
        val parsed = ChatMarkdownParser.parse(raw)
        assertTrue(parsed.displayText.contains("▎ quoted text"))
        assertTrue(parsed.displayText.contains("• item one"))
        assertTrue(parsed.spans.any { it.style == ChatMarkdownStyle.QUOTE })
        assertTrue(parsed.spans.any { it.style == ChatMarkdownStyle.LIST_MARKER })
        assertTrue(parsed.spans.any { it.style == ChatMarkdownStyle.CODE_BLOCK })
        assertFalse(ChatMarkdownParser.stripToPlainPreview(raw).contains("**"))
    }

    @Test
    fun formatter_togglesWrapAndLinePrefixes() {
        val wrapped = ChatMarkdownFormatter.applyFormat("hello world", 6, 11, ChatMarkdownFormat.BOLD)
        assertEquals("hello **world**", wrapped.text)
        assertEquals(8, wrapped.selectionStart)
        assertEquals(13, wrapped.selectionEnd)

        val unwrapped = ChatMarkdownFormatter.applyFormat(wrapped.text, wrapped.selectionStart, wrapped.selectionEnd, ChatMarkdownFormat.BOLD)
        assertEquals("hello world", unwrapped.text)

        val collapsed = ChatMarkdownFormatter.applyFormat("hi ", 3, 3, ChatMarkdownFormat.INLINE_CODE)
        assertEquals("hi ``", collapsed.text)
        assertEquals(4, collapsed.selectionStart)
        assertEquals(4, collapsed.selectionEnd)

        val quoted = ChatMarkdownFormatter.applyFormat("one\ntwo", 0, 7, ChatMarkdownFormat.QUOTE)
        assertEquals("> one\n> two", quoted.text)
        val unquoted = ChatMarkdownFormatter.applyFormat(quoted.text, 0, quoted.text.length, ChatMarkdownFormat.QUOTE)
        assertEquals("one\ntwo", unquoted.text)
    }

    @Test
    fun editWirePacket_roundTripsAndRejectsInvalid() {
        val encoded = ChatRichContentCodec.encodeEditWireBody("msg-42", "Updated **hello**", 1_700_000_000_000L)
        val decoded = ChatRichContentCodec.decodeWireBody(encoded)
        assertTrue(decoded is DecodedChatWire.Edit)
        val edit = decoded as DecodedChatWire.Edit
        assertEquals("msg-42", edit.targetMessageId)
        assertEquals("Updated **hello**", edit.newBody)
        assertEquals(1_700_000_000_000L, edit.editedAt)

        val invalid =
            ChatRichContentCodec.decodeWireBody(
                ChatRichContentCodec.encodeEditWireBody("   ", "hello", 1L),
            )
        assertTrue(invalid is DecodedChatWire.Invalid)
    }
}
