package dev.zophop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun parse_supportsQuoteListNumberedListAndCodeBlock() {
        val raw = "> quoted **text**\n- item one\n1. first\n2. second\n```\nval x = _y_\n```"
        val parsed = ChatMarkdownParser.parse(raw)
        assertTrue(parsed.displayText.contains("▎ quoted text"))
        assertTrue(parsed.displayText.contains("• item one"))
        assertTrue(parsed.displayText.contains("1. first"))
        assertTrue(parsed.displayText.contains("2. second"))
        assertTrue(parsed.spans.any { it.style == ChatMarkdownStyle.QUOTE })
        assertTrue(parsed.spans.any { it.style == ChatMarkdownStyle.LIST_MARKER })
        assertTrue(parsed.spans.any { it.style == ChatMarkdownStyle.CODE_BLOCK })
        assertFalse(ChatMarkdownParser.stripToPlainPreview(raw).contains("**"))
    }

    @Test
    fun parseForRawEditor_marksDelimitersAndContentWithExactRawIndices() {
        val raw = "**bold** `code`\n1. first"
        val spans = ChatMarkdownParser.parseForRawEditor(raw)
        assertTrue(spans.any { it.role == ChatMarkdownEditorRole.MARKER && raw.substring(it.start, it.end) == "**" })
        assertTrue(spans.any { it.role == ChatMarkdownEditorRole.BOLD && raw.substring(it.start, it.end) == "bold" })
        assertTrue(spans.any { it.role == ChatMarkdownEditorRole.INLINE_CODE && raw.substring(it.start, it.end) == "code" })
        assertTrue(spans.any { it.role == ChatMarkdownEditorRole.LIST_MARKER && raw.substring(it.start, it.end) == "1. " })
    }

    @Test
    fun formatter_togglesWrapAndSmartWordAndEnclosingWrapper() {
        val wrapped = ChatMarkdownFormatter.applyFormat("hello world", 6, 11, ChatMarkdownFormat.BOLD)
        assertEquals("hello **world**", wrapped.text)
        assertEquals(8, wrapped.selectionStart)
        assertEquals(13, wrapped.selectionEnd)

        val unwrapped = ChatMarkdownFormatter.applyFormat(wrapped.text, wrapped.selectionStart, wrapped.selectionEnd, ChatMarkdownFormat.BOLD)
        assertEquals("hello world", unwrapped.text)

        // Smart word wrap with collapsed cursor inside word
        val wordWrapped = ChatMarkdownFormatter.applyFormat("hello world", 2, 2, ChatMarkdownFormat.BOLD)
        assertEquals("**hello** world", wordWrapped.text)
        assertEquals(2, wordWrapped.selectionStart)
        assertEquals(7, wordWrapped.selectionEnd)

        // Toggling off with cursor anywhere inside enclosing wrapper
        val innerUnwrap = ChatMarkdownFormatter.applyFormat("**hello world**", 5, 5, ChatMarkdownFormat.BOLD)
        assertEquals("hello world", innerUnwrap.text)

        // Collapsed cursor adjacent to whitespace inserts empty pair
        val collapsed = ChatMarkdownFormatter.applyFormat("hi ", 3, 3, ChatMarkdownFormat.INLINE_CODE)
        assertEquals("hi ``", collapsed.text)
        assertEquals(4, collapsed.selectionStart)
        assertEquals(4, collapsed.selectionEnd)
    }

    @Test
    fun formatter_prefixesSkipBlankLinesAndSupportNumberedLists() {
        val quoted = ChatMarkdownFormatter.applyFormat("one\n\ntwo", 0, 8, ChatMarkdownFormat.QUOTE)
        assertEquals("> one\n\n> two", quoted.text)
        val unquoted = ChatMarkdownFormatter.applyFormat(quoted.text, 0, quoted.text.length, ChatMarkdownFormat.QUOTE)
        assertEquals("one\n\ntwo", unquoted.text)

        val numbered = ChatMarkdownFormatter.applyFormat("alpha\n\nbeta", 0, 11, ChatMarkdownFormat.NUMBERED_LIST)
        assertEquals("1. alpha\n\n2. beta", numbered.text)
        val unnumbered = ChatMarkdownFormatter.applyFormat(numbered.text, 0, numbered.text.length, ChatMarkdownFormat.NUMBERED_LIST)
        assertEquals("alpha\n\nbeta", unnumbered.text)
    }

    @Test
    fun formatter_detectsActiveFormatsAndHandlesEnterContinuation() {
        val active = ChatMarkdownFormatter.activeFormats("- **hello**", 5, 5)
        assertTrue(ChatMarkdownFormat.BOLD in active)
        assertTrue(ChatMarkdownFormat.BULLET_LIST in active)
        assertFalse(ChatMarkdownFormat.ITALIC in active)

        val nextBullet = ChatMarkdownFormatter.handleEnterKey("- first", 7, 7)
        assertNotNull(nextBullet)
        assertEquals("- first\n- ", nextBullet?.text)

        val exitBullet = ChatMarkdownFormatter.handleEnterKey("- first\n- ", 10, 10)
        assertNotNull(exitBullet)
        assertEquals("- first\n", exitBullet?.text)

        val nextNumber = ChatMarkdownFormatter.handleEnterKey("3. third", 8, 8)
        assertEquals("3. third\n4. ", nextNumber?.text)

        val nextQuote = ChatMarkdownFormatter.handleEnterKey("> note", 6, 6)
        assertEquals("> note\n> ", nextQuote?.text)

        assertNull(ChatMarkdownFormatter.handleEnterKey("plain text", 10, 10))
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

    @Test
    fun checklist_parsesItemsMapsIndicesAndSupportsFormatter() {
        val raw = "Groceries\n- [ ] Milk\n- [x] Eggs"
        val parsed = ChatMarkdownParser.parse(raw)
        assertTrue(parsed.hasMarkdown)
        assertEquals("Groceries\n☐ Milk\n☑ Eggs", parsed.displayText)

        val uncheckedSpan = parsed.spans.first { it.style == ChatMarkdownStyle.CHECKLIST_UNCHECKED }
        assertEquals(1, uncheckedSpan.checklistLineIndex)
        val checkedSpan = parsed.spans.first { it.style == ChatMarkdownStyle.CHECKLIST_CHECKED }
        assertEquals(2, checkedSpan.checklistLineIndex)
        val checkedTextSpan = parsed.spans.first { it.style == ChatMarkdownStyle.CHECKLIST_TEXT_CHECKED }
        assertEquals("Eggs", parsed.displayText.substring(checkedTextSpan.start, checkedTextSpan.end))

        // origToDisplay keeps positions after `- [ ] ` aligned with `Milk`
        val rawMilkIdx = raw.indexOf("Milk")
        assertEquals(parsed.displayText.indexOf("Milk"), parsed.origToDisplay[rawMilkIdx])

        // Formatter converts bullets -> checklist and toggles back cleanly
        val fromBullet = ChatMarkdownFormatter.applyFormat("- item", 6, 6, ChatMarkdownFormat.CHECKLIST)
        assertEquals("- [ ] item", fromBullet.text)
        assertTrue(ChatMarkdownFormat.CHECKLIST in ChatMarkdownFormatter.activeFormats(fromBullet.text, 6, 6))
        assertFalse(ChatMarkdownFormat.BULLET_LIST in ChatMarkdownFormatter.activeFormats(fromBullet.text, 6, 6))

        val removed = ChatMarkdownFormatter.applyFormat(fromBullet.text, 6, 6, ChatMarkdownFormat.CHECKLIST)
        assertEquals("item", removed.text)

        // Enter continuation & exit
        val cont = ChatMarkdownFormatter.handleEnterKey("- [x] done", 10, 10)
        assertEquals("- [x] done\n- [ ] ", cont?.text)
        val exit = ChatMarkdownFormatter.handleEnterKey("- [x] done\n- [ ] ", 17, 17)
        assertEquals("- [x] done\n", exit?.text)
    }

    @Test
    fun checklist_toggleAndCollaborativeValidation() {
        val original = "Trip\n- [ ] Book flights\n- [x] Pack bags"
        val toggled = ChatMarkdownParser.toggleChecklistItem(original, 1)
        assertEquals("Trip\n- [x] Book flights\n- [x] Pack bags", toggled)
        val untoggled = ChatMarkdownParser.toggleChecklistItem(toggled!!, 2)
        assertEquals("Trip\n- [x] Book flights\n- [ ] Pack bags", untoggled)
        assertNull(ChatMarkdownParser.toggleChecklistItem(original, 0))
        assertNull(ChatMarkdownParser.toggleChecklistItem(original, 99))

        assertTrue(ChatMarkdownParser.isChecklistOnlyToggle(original, toggled))
        assertTrue(ChatMarkdownParser.isChecklistOnlyToggle(original, untoggled!!))
        assertFalse(ChatMarkdownParser.isChecklistOnlyToggle(original, original))
        assertFalse(
            ChatMarkdownParser.isChecklistOnlyToggle(
                original,
                "Trip\n- [x] Book hotels\n- [x] Pack bags",
            ),
        )
        assertFalse(
            ChatMarkdownParser.isChecklistOnlyToggle(
                original,
                "Trip\n* [x] Book flights\n- [x] Pack bags",
            ),
        )
        assertFalse(
            ChatMarkdownParser.isChecklistOnlyToggle(
                original,
                "Trip\n- [x] Book flights",
            ),
        )
    }

    @Test
    fun checklist_splitBlocksSkipsCodeFencesAndPreservesLineIndices() {
        val raw = "Plan\n- [ ] Alpha\n```\n- [ ] not a task\n```\n- [x] Beta"
        assertTrue(ChatMarkdownParser.containsChecklist(raw))
        assertFalse(ChatMarkdownParser.containsChecklist("```\n- [ ] fenced only\n```"))
        assertFalse(ChatMarkdownParser.containsChecklist("Normal message"))

        val blocks = ChatMarkdownParser.splitChecklistBlocks(raw)
        assertEquals(4, blocks.size)
        assertTrue(blocks[0] is ChatChecklistBlock.TextBlock)
        assertEquals("Plan", (blocks[0] as ChatChecklistBlock.TextBlock).text)
        val firstItem = blocks[1] as ChatChecklistBlock.Item
        assertEquals(1, firstItem.lineIndex)
        assertFalse(firstItem.checked)
        assertEquals("Alpha", firstItem.text)
        assertTrue(blocks[2] is ChatChecklistBlock.TextBlock)
        val secondItem = blocks[3] as ChatChecklistBlock.Item
        assertEquals(5, secondItem.lineIndex)
        assertTrue(secondItem.checked)
        assertEquals("Beta", secondItem.text)

        val longRaw = (1..9).joinToString("\n") { "- [ ] Item $it" }
        val longBlocks = ChatMarkdownParser.splitChecklistBlocks("Header\n$longRaw")
        val collapsed = ChatMarkdownParser.takeChecklistBlocks(longBlocks, 6)
        assertEquals(7, collapsed.size)
        assertEquals(6, collapsed.count { it is ChatChecklistBlock.Item })
        assertEquals("Header", (collapsed.first() as ChatChecklistBlock.TextBlock).text)
    }
}
