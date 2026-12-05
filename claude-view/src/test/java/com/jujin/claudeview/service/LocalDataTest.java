package com.jujin.claudeview.service;

import com.jujin.claudeview.model.MemoryFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class LocalDataTest {
    @TempDir Path home;
    private String previousHome;
    private ClaudeDataService data;
    private MemoryService memories;
    private SessionService sessions;
    private ConversationService conversations;
    private static final String PROJECT = "-work-app";
    private static final String ID = "abcdefgh1234";

    @BeforeEach void setUp() throws Exception {
        previousHome = System.getProperty("user.home");
        System.setProperty("user.home", home.toString());
        data = new ClaudeDataServiceImpl();
        sessions = new SessionServiceImpl(data);
        memories = new MemoryServiceImpl(data);
        conversations = new ConversationServiceImpl(data, sessions);
        Files.createDirectories(data.memoryPath(PROJECT));
    }

    @AfterEach void resetHome() {
        System.setProperty("user.home", previousHome);
    }

    private MemoryFile readMemory(String text) throws Exception {
        Files.writeString(data.memoryPath(PROJECT).resolve("note.md"), text);
        return memories.getMemory(PROJECT, "note.md");
    }

    private String title(String id, String transcript) throws Exception {
        Files.writeString(data.conversationPath(PROJECT, id), transcript);
        return conversations.getSessionInfo(PROJECT, id).title();
    }

    @Test void plainMarkdownDoesNotInventMetadata() throws Exception {
        var note = readMemory("An example\nname: example\ntype: user\noriginSessionId: demo");
        assertEquals("note", note.name());
        assertEquals("reference", note.type());
        assertNull(note.originSessionId());
    }

    @Test void emptyDescriptionDoesNotConsumeTheNextYamlKey() throws Exception {
        assertEquals("", readMemory("---\nname: One\ndescription: \nmetadata:\n  type: user\n---\nBody").description());
    }

    @Test void separatorInsideDescriptionDoesNotEndFrontmatter() throws Exception {
        assertEquals("Body", readMemory("---\r\nname: Sizes\r\ndescription: Before --- after\r\n---\r\nBody").content());
    }

    @Test void savingAndReadingKeepsMarkdownCodeIndentationAndFinalNewline() {
        String body = "    code example\n\nend  \n";
        memories.saveMemory(PROJECT, "note.md", new MemoryFile("Sample", "", "user", PROJECT, "note.md", body, null, 0));
        assertEquals(body, memories.getMemory(PROJECT, "note.md").content());
    }

    @Test void globalMemoriesIncludeProjectsWithoutAnIndex() throws Exception {
        readMemory("A standalone memory.");
        assertEquals(1, memories.listAllMemories().size());
    }

    @Test void shortTranscriptNamesCanBeOpened() throws Exception {
        assertEquals("old", title("old", "{}"));
    }

    @Test void userTextBlocksProvideTheSessionTitle() throws Exception {
        assertEquals("First question", title(ID, """
            {"type":"user","message":{"content":[{"type":"text","text":"First question"}]}}
            """));
    }

    @Test void generatedTitleOverridesInitialPrompt() throws Exception {
        assertEquals("Release checklist", title(ID, """
            {"type":"user","message":{"content":"Please help"}}
            {"type":"ai-title","aiTitle":"Release checklist"}
            """));
    }

    @Test void firstPromptMatchingTheFallbackRemainsTheTitle() throws Exception {
        assertEquals("abcdefgh", title(ID, """
            {"type":"user","message":{"content":"abcdefgh"}}
            {"type":"user","message":{"content":"Second question"}}
            """));
    }

    @Test void truncatingTheTitleKeepsWholeUnicodeCharacters() throws Exception {
        String prefix = "x".repeat(79);
        assertEquals(prefix + "😀...", title(ID, "{\"type\":\"user\",\"message\":{\"content\":\"" + prefix + "😀finish\"}}"));
    }

    @Test void unfinishedSessionRecordDoesNotHideOtherActiveSessions() throws Exception {
        Files.createDirectories(data.sessionsPath());
        Files.writeString(data.sessionsPath().resolve("opening.json"), "{");
        Files.writeString(data.sessionsPath().resolve("ready.json"), "{\"sessionId\":\"ready\"}");
        assertTrue(sessions.findActive(PROJECT, "ready"));
        assertEquals(1, sessions.listActive().size());
    }

    @Test void sessionSearchIsIndependentOfComputerLocale() throws Exception {
        Files.writeString(data.conversationPath(PROJECT, ID), "{\"type\":\"user\",\"message\":{\"content\":\"FILE\"}}");
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals(1, conversations.searchInSession(PROJECT, ID, "file").size());
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test void conversationPagingHandlesOffsetsBeforeStart() throws Exception {
        Files.writeString(data.conversationPath(PROJECT, ID), "{}\n{}");
        var page = conversations.readConversation(PROJECT, ID, -1, 1);
        assertEquals(0, page.offset());
        assertEquals(1, page.lines().getFirst().lineNumber());
    }
}
