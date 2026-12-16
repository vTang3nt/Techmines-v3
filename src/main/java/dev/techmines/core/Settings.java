package dev.techmines.core;

public class Settings {
    public boolean debugLog = true;
    public boolean chatReadout = true;
    public boolean moduleDetection = true;
    public int frenzyDefaultDurationSec = 60;
    public int autoSaveSeconds = 30;
    public int historyLimit = 2000;
    /** Regex for the chat line shown when a dungeon wave is cleared (matched against the first line; wording not yet confirmed). */
    public String waveClearedPattern = "\\bwave\\b.*\\b(clear(?:ed)?|complet(?:e|ed))\\b|\\b(clear(?:ed)?|complet(?:e|ed))\\b.*\\bwave\\b";

    // ---- Auto Fish (it is OFF every time the game starts) ----
    /** GLFW key codes. 71 = G, 72 = H. */
    /** HUD on/off key (74 = J). */
    public int hudKey = 74;
    public int autoFishKey = 71;
    public int autoFishTestKey = 72;
    /** Test mode only watches and reports; it never clicks. Press the test key in game to go live. */
    public boolean autoFishTestMode = true;
    public int autoFishMinDelayMs = 250;
    public int autoFishMaxDelayMs = 750;
    public int autoFishRecastDelayMs = 700;
    public boolean autoFishRequireRod = true;
    public boolean fishingDebug = true;
    /** Regex matched against text found near the bobber. */
    public String fishPromptPattern = "\\bbite\\b";
    /** How close (in blocks) to your bobber the prompt text must be. */
    public double fishPromptRadius = 3.0;
}
