package com.simplestructurescanner.client.gui;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import javax.annotation.Nullable;

import org.lwjgl.opengl.GL11;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.biome.Biome;

import com.simplestructurescanner.client.ClientTextResolver;
import com.simplestructurescanner.client.ClientSettings;
import com.simplestructurescanner.client.integration.GameStagesIntegration;
import com.simplestructurescanner.client.integration.JourneyMapIntegration;
import com.simplestructurescanner.client.integration.VoxelMapIntegration;
import com.simplestructurescanner.client.integration.XaeroMinimapIntegration;
import com.simplestructurescanner.client.render.StructurePreviewRenderer;
import com.simplestructurescanner.config.SimpleStructureScannerConfig;
import com.simplestructurescanner.network.NetworkHandler;
import com.simplestructurescanner.network.PacketRequestSafeTeleport;
import com.simplestructurescanner.structure.DimensionInfo;
import com.simplestructurescanner.structure.StructureInfo;
import com.simplestructurescanner.util.WorldUtils;
import com.simplestructurescanner.structure.StructureLocation;
import com.simplestructurescanner.structure.StructureProviderRegistry;
import com.simplestructurescanner.structure.StructureSearchOverrides;
import com.simplestructurescanner.structure.providers.recurrentcomplex.RecurrentComplexStructureProvider;
import com.simplestructurescanner.searching.StructureSearchManager;


/**
 * Main GUI for the Structure Scanner.
 * Split design with structure list on the left and details on the right.
 */
public class GuiStructureScanner extends GuiScreen {
    private static final int BUTTON_I18N = 1;
    private static final int BUTTON_SHOW_NON_SEARCHABLE = 2;
    private static final int BUTTON_SHOW_CURRENT_DIMENSION = 3;
    private static final int TOOLTIP_PADDING = 6;
    private static final int TOOLTIP_ROW_HEIGHT = 10;
    private static final int TOOLTIP_COLUMN_SPACING = 8;
    private static final int TOOLTIP_VERTICAL_OFFSET = 12;
    private static final int TOOLTIP_RIGHT_OFFSET = 12;
    private static final int TOOLTIP_LEFT_OFFSET = 4;

    private GuiTextField filterField;
    private StructureListWidget listWidget;
    private ResourceLocation selected;
    private StructureInfo selectedInfo;

    // Double-click detection
    private long lastClickTime = 0L;
    private ResourceLocation lastClickId = null;
    private static final long DOUBLE_CLICK_TIME = 500L;

    // Button bounds
    private int blocksButtonX, blocksButtonY, blocksButtonW, blocksButtonH;
    private boolean blocksButtonVisible = false;
    private int lootButtonX, lootButtonY, lootButtonW, lootButtonH;
    private boolean lootButtonVisible = false;
    private int entitiesButtonX, entitiesButtonY, entitiesButtonW, entitiesButtonH;
    private boolean entitiesButtonVisible = false;
    private int refreshButtonX, refreshButtonY, refreshButtonW, refreshButtonH;
    private boolean refreshButtonVisible = false;
    private int prevButtonX, prevButtonY, prevButtonW, prevButtonH;
    private boolean prevButtonVisible = false;
    private int nextButtonX, nextButtonY, nextButtonW, nextButtonH;
    private boolean nextButtonVisible = false;
    private int blacklistButtonX, blacklistButtonY, blacklistButtonW, blacklistButtonH;
    private boolean blacklistButtonVisible = false;
    private int teleportButtonX, teleportButtonY, teleportButtonW, teleportButtonH;
    private boolean teleportButtonVisible = false;
    private int mapButtonX, mapButtonY, mapButtonW, mapButtonH;
    private boolean mapButtonVisible = false;

    // Modal windows
    private GuiBlocksWindow blocksWindow = null;
    private GuiLootWindow lootWindow = null;
    private GuiEntitiesWindow entitiesWindow = null;
    private GuiPreviewWindow previewWindow = null;
    private GuiConfirmDialog confirmDialog = null;

    // Panel bounds
    private int panelMaxY = Integer.MAX_VALUE;

    // Biome tooltip data (set during drawRightPanel, rendered in drawBiomeTooltip)
    private List<String> tooltipBiomes = null;
    private int tooltipBiomesLabelX, tooltipBiomesLabelY, tooltipBiomesLabelW;

    // Dimension tooltip data (set during drawRightPanel, rendered in drawDimensionTooltip)
    private List<String> tooltipDimensions = null;
    private int tooltipDimensionsLabelX, tooltipDimensionsLabelY, tooltipDimensionsLabelW;

    // Structure preview (3D block rendering)
    private int previewX, previewY, previewSize;
    private StructurePreviewRenderer previewRenderer = null;
    private ResourceLocation lastRenderedStructure = null;

    @Nullable
    private final GuiScreen returnScreen;

    @Nullable
    private final ResourceLocation initialSelectedStructure;
    private final boolean rememberInitialSelection;

    public GuiStructureScanner() {
        this(null, null, true);
    }

    public GuiStructureScanner(@Nullable ResourceLocation initialSelectedStructure, boolean rememberInitialSelection) {
        this(null, initialSelectedStructure, rememberInitialSelection);
    }

    public GuiStructureScanner(@Nullable GuiScreen returnScreen, @Nullable ResourceLocation initialSelectedStructure,
            boolean rememberInitialSelection) {
        this.returnScreen = returnScreen;
        this.initialSelectedStructure = initialSelectedStructure;
        this.rememberInitialSelection = rememberInitialSelection;
        StructureSearchOverrides.setActiveStageSnapshot(GameStagesIntegration.captureClientStages());
    }

    private boolean hasMapWaypointSupport() {
        return JourneyMapIntegration.isJourneyMapAvailable()
            || VoxelMapIntegration.isVoxelMapAvailable()
            || XaeroMinimapIntegration.isXaeroMinimapAvailable();
    }

    private String getI18nButtonString() {
        return ClientSettings.i18nNames ? I18n.format("gui.structurescanner.i18nIDs.on") : I18n.format("gui.structurescanner.i18nIDs.off");
    }

    private String getNonSearchableButtonString() {
        return ClientSettings.showNonSearchable
            ? I18n.format("gui.structurescanner.nonSearchable.on")
            : I18n.format("gui.structurescanner.nonSearchable.off");
    }

    private String getCurrentDimensionButtonString() {
        return ClientSettings.showCurrentDimensionOnly
            ? I18n.format("gui.structurescanner.currentDimension.on")
            : I18n.format("gui.structurescanner.currentDimension.off");
    }

    @Override
    public void initGui() {
        int leftWidth = Math.min(width / 2, 250);
        int listWidth = leftWidth - 20;
        int splitSpacing = 2;
        int toggleButtonWidth = (listWidth - splitSpacing) / 2;
        int searchableButtonY = height - 30;
        int topToggleButtonY = searchableButtonY - 22;
        filterField = new GuiTextField(0, fontRenderer, 10, 10, leftWidth - 20, 14);
        filterField.setText(SimpleStructureScannerConfig.getClientFilterText());
        listWidget = new StructureListWidget(10, 30, listWidth, height - 92, fontRenderer, this);
        this.buttonList.clear();

        this.buttonList.add(new GuiButton(BUTTON_I18N, 10, topToggleButtonY, toggleButtonWidth, 20,
            getI18nButtonString()));
        this.buttonList.add(new GuiButton(BUTTON_SHOW_CURRENT_DIMENSION,
            10 + toggleButtonWidth + splitSpacing,
            topToggleButtonY,
            listWidth - toggleButtonWidth - splitSpacing,
            20,
            getCurrentDimensionButtonString()));
        this.buttonList.add(new GuiButton(BUTTON_SHOW_NON_SEARCHABLE, 10, searchableButtonY, listWidth, 20,
            getNonSearchableButtonString()));

        if (initialSelectedStructure != null && StructureProviderRegistry.getStructureInfo(initialSelectedStructure) != null) {
            selectStructure(initialSelectedStructure, rememberInitialSelection);
        } else {
            // Restore last selected structure
            String lastStructure = SimpleStructureScannerConfig.getClientLastSelectedStructure();
            if (lastStructure != null && !lastStructure.isEmpty()) {
                ResourceLocation id = new ResourceLocation(lastStructure);
                if (StructureProviderRegistry.getStructureInfo(id) != null) selectStructure(id);
            }
        }

        // Restore modal windows if they were hidden for navigation
        if (blocksWindow != null) blocksWindow.restoreIfHiddenForNavigation();
        if (lootWindow != null) lootWindow.restoreIfHiddenForNavigation();
        if (entitiesWindow != null) entitiesWindow.restoreIfHiddenForNavigation();
        if (previewWindow != null) previewWindow.restoreIfHiddenForNavigation();
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        clearPreviewRenderer();
        previewWindow = null;
    }

    private void closeScreen() {
        mc.displayGuiScreen(this.returnScreen);
    }

    public void selectStructure(@Nullable ResourceLocation id) {
        selectStructure(id, true);
    }

    public void selectStructure(@Nullable ResourceLocation id, boolean rememberSelection) {
        this.selected = id;
        this.selectedInfo = id != null ? StructureProviderRegistry.getStructureInfo(id) : null;

        if (rememberSelection) {
            SimpleStructureScannerConfig.setClientLastSelectedStructure(id != null ? id.toString() : "");
        }
    }

    public ResourceLocation getSelectedStructure() {
        return selected;
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == BUTTON_I18N) {
            ClientSettings.setI18nNames(!ClientSettings.i18nNames);
            button.displayString = getI18nButtonString();
            listWidget.applyFilter();

            return;
        }

        if (button.id == BUTTON_SHOW_NON_SEARCHABLE) {
            ClientSettings.setShowNonSearchable(!ClientSettings.showNonSearchable);
            button.displayString = getNonSearchableButtonString();
            listWidget.applyFilter();

            return;
        }

        if (button.id == BUTTON_SHOW_CURRENT_DIMENSION) {
            ClientSettings.setShowCurrentDimensionOnly(!ClientSettings.showCurrentDimensionOnly);
            button.displayString = getCurrentDimensionButtonString();
            listWidget.applyFilter();
        }
    }

    @Override
    public void updateScreen() {
        filterField.updateCursorCounter();
        String newFilter = filterField.getText();
        listWidget.setFilter(newFilter);
        listWidget.refreshVisibilityFilters();
        SimpleStructureScannerConfig.setClientFilterText(newFilter);
    }

    private boolean shouldShowInList(ResourceLocation id, @Nullable Integer currentDimensionId) {
        if (currentDimensionId != null
                && StructureProviderRegistry.isStructureHiddenInDimension(id, currentDimensionId)) {
            return false;
        }

        if (!ClientSettings.showNonSearchable
                && !StructureProviderRegistry.canBeSearched(id, currentDimensionId)) {
            return false;
        }

        if (!ClientSettings.showCurrentDimensionOnly || currentDimensionId == null) return true;

        StructureInfo info = StructureProviderRegistry.getStructureInfo(id);
        if (info == null) return true;

        return info.isValidForDimension(currentDimensionId);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        // Handle confirmation dialog first (highest priority)
        if (confirmDialog != null && confirmDialog.handleKey(keyCode)) return;

        // Handle modal windows first
        if (previewWindow != null && previewWindow.handleKey(keyCode)) return;
        if (blocksWindow != null && blocksWindow.handleKey(keyCode)) return;
        if (lootWindow != null && lootWindow.handleKey(keyCode)) return;
        if (entitiesWindow != null && entitiesWindow.handleKey(keyCode)) return;

        if (filterField.textboxKeyTyped(typedChar, keyCode)) return;
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (filterField.isFocused()) {
                filterField.setFocused(false);
            } else {
                closeScreen();
            }

            return;
        }

        if (listWidget.handleKey(keyCode)) return;

        boolean modalOpen = (confirmDialog != null && confirmDialog.isVisible())
            || (previewWindow != null && previewWindow.isVisible())
            || (blocksWindow != null && blocksWindow.isVisible())
            || (lootWindow != null && lootWindow.isVisible())
            || (entitiesWindow != null && entitiesWindow.isVisible());
        boolean searchCharacter = ChatAllowedCharacters.isAllowedCharacter(typedChar)
            && !isKeyComboCtrlA(keyCode) && !isKeyComboCtrlC(keyCode) && !isKeyComboCtrlX(keyCode);
        if (SimpleStructureScannerConfig.client.filterAutoFocus && !filterField.isFocused() && !modalOpen
            && (searchCharacter || isKeyComboCtrlV(keyCode))) {
            filterField.setFocused(true);
            if (filterField.textboxKeyTyped(typedChar, keyCode)) return;
        }

        super.keyTyped(typedChar, keyCode);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        // Handle confirmation dialog first (highest priority)
        if (confirmDialog != null && confirmDialog.handleClick(mouseX, mouseY, mouseButton)) return;

        // Handle modal windows first
        if (previewWindow != null && previewWindow.handleClick(mouseX, mouseY, mouseButton)) return;
        if (blocksWindow != null && blocksWindow.handleClick(mouseX, mouseY, mouseButton)) return;
        if (lootWindow != null && lootWindow.handleClick(mouseX, mouseY, mouseButton)) return;
        if (entitiesWindow != null && entitiesWindow.handleClick(mouseX, mouseY, mouseButton)) return;

        // Right-click on filter field clears it
        if (mouseButton == 1 &&
            mouseX >= filterField.x && mouseX <= filterField.x + filterField.width &&
            mouseY >= filterField.y && mouseY <= filterField.y + filterField.height) {
            filterField.setText("");
        }

        filterField.mouseClicked(mouseX, mouseY, mouseButton);

        if (mouseButton == 0) {
            // Check button clicks
            if (blocksButtonVisible && isInBounds(mouseX, mouseY, blocksButtonX, blocksButtonY, blocksButtonW, blocksButtonH)) {
                openBlocksWindow();

                return;
            }
            if (lootButtonVisible && isInBounds(mouseX, mouseY, lootButtonX, lootButtonY, lootButtonW, lootButtonH)) {
                openLootWindow();

                return;
            }
            if (entitiesButtonVisible && isInBounds(mouseX, mouseY, entitiesButtonX, entitiesButtonY, entitiesButtonW, entitiesButtonH)) {
                openEntitiesWindow();

                return;
            }
            if (refreshButtonVisible && isInBounds(mouseX, mouseY, refreshButtonX, refreshButtonY, refreshButtonW, refreshButtonH)) {
                StructureSearchManager.refreshSearch(selected);

                return;
            }
            if (prevButtonVisible && isInBounds(mouseX, mouseY, prevButtonX, prevButtonY, prevButtonW, prevButtonH)) {
                StructureSearchManager.previousResult(selected);

                return;
            }
            if (nextButtonVisible && isInBounds(mouseX, mouseY, nextButtonX, nextButtonY, nextButtonW, nextButtonH)) {
                StructureSearchManager.skipCurrent(selected);

                return;
            }
            if (blacklistButtonVisible && isInBounds(mouseX, mouseY, blacklistButtonX, blacklistButtonY, blacklistButtonW, blacklistButtonH)) {
                showBlacklistConfirmation();

                return;
            }
            if (teleportButtonVisible && isInBounds(mouseX, mouseY, teleportButtonX, teleportButtonY, teleportButtonW, teleportButtonH)) {
                teleportToLocation();

                return;
            }
            if (mapButtonVisible && isInBounds(mouseX, mouseY, mapButtonX, mapButtonY, mapButtonW, mapButtonH)) {
                openMapWaypoint();

                return;
            }

            // Check preview click
            if (isInBounds(mouseX, mouseY, previewX, previewY, previewSize, previewSize)) {
                openPreviewWindow();

                return;
            }

            // Check list widget
            listWidget.handleClick(mouseX, mouseY);
        }

        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    private boolean isInBounds(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
    }

    private void openBlocksWindow() {
        if (selected == null || selectedInfo == null) return;

        blocksWindow = new GuiBlocksWindow(this, selected, selectedInfo);
        blocksWindow.show();
    }

    private void openLootWindow() {
        if (selected == null || selectedInfo == null) return;

        lootWindow = new GuiLootWindow(this, selected, selectedInfo);
        lootWindow.show();
    }

    private void openEntitiesWindow() {
        if (selected == null || selectedInfo == null) return;

        entitiesWindow = new GuiEntitiesWindow(this, selected, selectedInfo);
        entitiesWindow.show();
    }

    private void openPreviewWindow() {
        if (selected == null || selectedInfo == null) return;
        if (selectedInfo.getPreviewSnapshot().isEmpty()) return;

        boolean needsRebuild = previewRenderer == null || lastRenderedStructure == null || !lastRenderedStructure.equals(selected);
        if (needsRebuild) {
            buildPreviewRenderer(selectedInfo);
            lastRenderedStructure = selected;
        }

        if (previewRenderer == null) return;

        String name = ClientTextResolver.resolve(selectedInfo.getDisplayName());
        String title = I18n.format("gui.structurescanner.preview.title", name);
        previewWindow = GuiPreviewWindow.createScannerPreview(title, previewRenderer);
        previewWindow.show();
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        if (listWidget != null) listWidget.handleDrag(mouseX, mouseY);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        super.mouseReleased(mouseX, mouseY, state);
        if (listWidget != null) listWidget.handleRelease();
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();

        int wheel = Mouse.getDWheel();
        if (wheel == 0) return;

        // Check if modal is blocking scroll
        int mouseX = Mouse.getEventX() * this.width / this.mc.displayWidth;
        int mouseY = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1;

        if (previewWindow != null && previewWindow.handleMouseInput(mouseX, mouseY, wheel)) return;
        if (blocksWindow != null && blocksWindow.isMouseOver(mouseX, mouseY)) return;
        if (entitiesWindow != null && entitiesWindow.handleMouseInput(mouseX, mouseY, wheel)) return;
        if (lootWindow != null && lootWindow.handleMouseInput(mouseX, mouseY, wheel)) return;

        listWidget.handleScroll(wheel);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();

        // Check if any modal is blocking
        boolean modalBlocking = (previewWindow != null && previewWindow.isMouseOver(mouseX, mouseY)) ||
                                (blocksWindow != null && blocksWindow.isMouseOver(mouseX, mouseY)) ||
                                (lootWindow != null && lootWindow.isMouseOver(mouseX, mouseY)) ||
                                (entitiesWindow != null && entitiesWindow.isMouseOver(mouseX, mouseY));

        int effectiveMouseX = modalBlocking ? -1 : mouseX;
        int effectiveMouseY = modalBlocking ? -1 : mouseY;

        filterField.drawTextBox();
        listWidget.draw(effectiveMouseX, effectiveMouseY);
        drawRightPanel(effectiveMouseX, effectiveMouseY, partialTicks);

        super.drawScreen(mouseX, mouseY, partialTicks);

        // Draw modal windows on top
        if (blocksWindow != null && blocksWindow.isVisible()) {
            blocksWindow.draw(mouseX, mouseY, partialTicks);
            blocksWindow.drawTooltips(mouseX, mouseY);
        }
        if (lootWindow != null && lootWindow.isVisible()) {
            lootWindow.draw(mouseX, mouseY, partialTicks);
            lootWindow.drawTooltips(mouseX, mouseY);
        }
        if (entitiesWindow != null && entitiesWindow.isVisible()) {
            entitiesWindow.draw(mouseX, mouseY, partialTicks);
            entitiesWindow.drawTooltips(mouseX, mouseY);
        }
        if (previewWindow != null && previewWindow.isVisible()) {
            previewWindow.draw(mouseX, mouseY, partialTicks);
            previewWindow.drawTooltips(mouseX, mouseY);
        }

        // Draw confirmation dialog on very top
        if (confirmDialog != null && confirmDialog.isVisible()) {
            confirmDialog.draw(mouseX, mouseY, partialTicks);
        }

        // Draw tooltips on top of everything except modals
        if (!modalBlocking) {
            drawBiomeTooltip(mouseX, mouseY);
            drawDimensionTooltip(mouseX, mouseY);
            drawMapTooltip(mouseX, mouseY);
            drawSmallPreviewTooltip(mouseX, mouseY);
        }
    }

    private void drawRightPanel(int mouseX, int mouseY, float partialTicks) {
        int leftWidth = Math.min(width / 2, 250);
        int panelX = leftWidth + 10;
        int panelY = 10;
        int panelW = width - panelX - 20;
        int panelH = height - 40;
        panelMaxY = panelY + panelH - 6;

        // Reset button visibility
        blocksButtonVisible = false;
        lootButtonVisible = false;
        entitiesButtonVisible = false;
        refreshButtonVisible = false;
        prevButtonVisible = false;
        nextButtonVisible = false;
        blacklistButtonVisible = false;
        teleportButtonVisible = false;
        mapButtonVisible = false;

        // Clear tooltip data
        tooltipBiomes = null;
        tooltipDimensions = null;

        Gui.drawRect(panelX, panelY, panelX + panelW, panelY + panelH, 0x80000000);

        if (selected == null) {
            String msg = I18n.format("gui.structurescanner.noSelection");
            fontRenderer.drawString(msg, panelX + 10, panelY + 10, 0xAAAAAA);

            return;
        }

        int textX = panelX + 6;
        int textY = panelY + 6;
        int textW = panelW - 12;
        int color = 0xFFFFFF;

        // Draw structure preview if layer data is available
        drawStructurePreview(textX, textY, panelW, panelH, textY);
        resetPanelTextRenderState();

        // Some TESRs can still spill pixels just below the preview even after state reset.
        // Repaint the text region so the details panel always starts from a clean surface.
        // Otherwise, some structures with TESRs (chests, etc) end up with no name.
        int previewBottom = previewY + previewSize;
        redrawPanelContentBackground(panelX, panelY, panelW, panelH, previewBottom + 1);

        textY = previewBottom + 10;

        // Structure name (localized)
        String displayName = selectedInfo != null ? ClientTextResolver.resolve(selectedInfo.getDisplayName()) : selected.getPath();
        String nameStr = I18n.format("gui.structurescanner.structureName", displayName);
        textY = drawElidedString(fontRenderer, nameStr, textX, textY, 14, textW, color);

        // Structure ID
        String idStr = I18n.format("gui.structurescanner.structureId", selected.toString());
        textY = drawElidedString(fontRenderer, idStr, textX, textY, 14, textW, 0xCCCCCC);

        // Mod origin (localized)
        String modNameKey = StructureProviderRegistry.getModNameForStructure(selected);
        String modName = ClientTextResolver.resolveKeyOrLiteral(modNameKey);
        String modStr = I18n.format("gui.structurescanner.modOrigin", modName);
        textY = drawElidedString(fontRenderer, modStr, textX, textY, 14, textW, 0xAADDFF);

        // Draw buttons
        int buttonY = textY;
        int buttonSpacing = 4;

        // Blocks button
        String blocksText = I18n.format("gui.structurescanner.blocksButton");
        blocksButtonW = fontRenderer.getStringWidth(blocksText) + 8;
        blocksButtonH = 12;
        blocksButtonX = textX;
        blocksButtonY = buttonY;
        blocksButtonVisible = true;

        boolean blocksHovered = isInBounds(mouseX, mouseY, blocksButtonX, blocksButtonY, blocksButtonW, blocksButtonH);
        drawButton(blocksButtonX, blocksButtonY, blocksButtonW, blocksButtonH, blocksText, blocksHovered);

        int buttonX = blocksButtonX + blocksButtonW + buttonSpacing;

        // Loot button
        String lootText = I18n.format("gui.structurescanner.lootButton");
        lootButtonW = fontRenderer.getStringWidth(lootText) + 8;
        lootButtonH = 12;
        lootButtonX = buttonX;
        lootButtonY = buttonY;
        lootButtonVisible = true;

        boolean lootHovered = isInBounds(mouseX, mouseY, lootButtonX, lootButtonY, lootButtonW, lootButtonH);
        drawButton(lootButtonX, lootButtonY, lootButtonW, lootButtonH, lootText, lootHovered);

        buttonX = lootButtonX + lootButtonW + buttonSpacing;

        // Entities button
        String entitiesText = I18n.format("gui.structurescanner.entitiesButton");
        entitiesButtonW = fontRenderer.getStringWidth(entitiesText) + 8;
        entitiesButtonH = 12;
        entitiesButtonX = buttonX;
        entitiesButtonY = buttonY;
        entitiesButtonVisible = true;

        boolean entitiesHovered = isInBounds(mouseX, mouseY, entitiesButtonX, entitiesButtonY, entitiesButtonW, entitiesButtonH);
        drawButton(entitiesButtonX, entitiesButtonY, entitiesButtonW, entitiesButtonH, entitiesText, entitiesHovered);

        textY += 14 + 12 + 4;

        // Structure size
        if (selectedInfo != null) {
            String sizeStr;
            if (selectedInfo.getSizeX() == 0 && selectedInfo.getSizeY() == 0 && selectedInfo.getSizeZ() == 0) {
                sizeStr = I18n.format("gui.structurescanner.structureSizeUnknown");
            } else {
                sizeStr = I18n.format("gui.structurescanner.structureSize",
                    selectedInfo.getSizeX(), selectedInfo.getSizeY(), selectedInfo.getSizeZ());
            }
            textY = drawElidedString(fontRenderer, sizeStr, textX, textY, 14, textW, 0xAAFFAA);
        }

        // Searchable status
        boolean canSearch = StructureProviderRegistry.canBeSearched(selected, getCurrentDimensionId());
        String searchableKey = canSearch ? "gui.structurescanner.searchableYes" : "gui.structurescanner.searchableNo";
        String searchableStr = I18n.format(searchableKey);
        int searchableColor = canSearch ? 0x55FF55 : 0xFF5555;
        textY = drawElidedString(fontRenderer, searchableStr, textX, textY, 14, textW, searchableColor);

        // Dimension info
        if (selectedInfo != null) {
            Set<DimensionInfo> dimensions = selectedInfo.getValidDimensions();
            int dimensionsCount = dimensions != null ? dimensions.size() : 0;
            boolean dimensionsUnknown = dimensions != null && dimensions.isEmpty();

            // Build dimension display
            String dimensionsLabel;
            int dimensionsLabelY = textY;
            if (dimensions == null) {
                dimensionsLabel = I18n.format("gui.structurescanner.dimension", I18n.format("gui.structurescanner.dimension.any"));
            } else if (dimensionsUnknown) {
                dimensionsLabel = I18n.format("gui.structurescanner.dimension", I18n.format("gui.structurescanner.unknown"));
            } else if (dimensionsCount == 1) {
                String dimName = ClientTextResolver.resolve(dimensions.iterator().next().getDisplayName());
                dimensionsLabel = I18n.format("gui.structurescanner.dimension", dimName);
            } else {
                // Multiple dimensions - show count with hover for full list
                dimensionsLabel = I18n.format("gui.structurescanner.dimension", dimensionsCount);
            }
            textY = drawElidedString(fontRenderer, dimensionsLabel, textX, textY, 14, textW, 0xFFCC99);

            // Store dimension tooltip data for later rendering
            if (dimensionsCount > 1) {
                // Sort dimensions alphabetically by display name
                List<String> sortedDimensions = new ArrayList<>();
                for (DimensionInfo dim : dimensions) sortedDimensions.add(ClientTextResolver.resolve(dim.getDisplayName()));
                sortedDimensions.sort(String::compareToIgnoreCase);

                // Deduplicate dimension names
                tooltipDimensions = new ArrayList<>(new LinkedHashSet<>(sortedDimensions));
                tooltipDimensionsLabelX = textX;
                tooltipDimensionsLabelY = dimensionsLabelY;
                tooltipDimensionsLabelW = fontRenderer.getStringWidth(dimensionsLabel);
            }

            // Biome info
            Set<Biome> biomes = selectedInfo.getValidBiomes();
            int biomesCount = biomes != null ? biomes.size() : 0;

            // Build biome display
            String biomesLabel;
            int biomesLabelY = textY;
            if (biomes == null) {
                biomesLabel = I18n.format("gui.structurescanner.biomes", I18n.format("gui.structurescanner.biomes.any"));
            } else if (biomes.isEmpty()) {
                biomesLabel = I18n.format("gui.structurescanner.biomes", I18n.format("gui.structurescanner.unknown"));
            } else if (biomesCount == 1) {
                String biomeName = biomes.iterator().next().getBiomeName();
                biomesLabel = I18n.format("gui.structurescanner.biomes", biomeName);
            } else {
                // Multiple biomes - show count with hover for full list
                biomesLabel = I18n.format("gui.structurescanner.biomes", biomesCount);
            }
            textY = drawElidedString(fontRenderer, biomesLabel, textX, textY, 14, textW, 0x99CCFF);

            // Store biome tooltip data for later rendering
            if (biomesCount > 1) {
                // Sort biomes: minecraft first, then alphabetically
                List<String> sortedBiomes = new ArrayList<>();
                for (Biome biome : biomes) sortedBiomes.add(biome.getBiomeName());
                sortedBiomes.sort(String::compareToIgnoreCase);

                // Deduplicate biome names
                tooltipBiomes = new ArrayList<>(new LinkedHashSet<>(sortedBiomes));
                tooltipBiomesLabelX = textX;
                tooltipBiomesLabelY = biomesLabelY;
                tooltipBiomesLabelW = fontRenderer.getStringWidth(biomesLabel);
            }

            // Rarity
            String rarity = ClientTextResolver.resolve(selectedInfo.getRarity());
            if (selectedInfo.getRarityValue() != null) {
                int rarityColor = selectedInfo.getRarityValue().getColor();
                textY = drawElidedString(fontRenderer, rarity, textX, textY, 14, textW, rarityColor);
            }
        }

        // Draw refresh and navigation buttons if structure is being tracked
        if (StructureSearchManager.isTracked(selected)) {
            textY += 10;

            String refreshText = I18n.format("gui.structurescanner.refreshButton");
            refreshButtonW = fontRenderer.getStringWidth(refreshText) + 8;
            refreshButtonH = 12;
            refreshButtonX = textX;
            refreshButtonY = textY;
            refreshButtonVisible = true;

            boolean refreshHovered = isInBounds(mouseX, mouseY, refreshButtonX, refreshButtonY, refreshButtonW, refreshButtonH);
            drawButton(refreshButtonX, refreshButtonY, refreshButtonW, refreshButtonH, refreshText, refreshHovered);

            int nextButtonX_local = refreshButtonX + refreshButtonW + buttonSpacing;

            // Draw navigation: < number >
            int skipOffset = StructureSearchManager.getSkipOffset(selected);
            String resultNumber = String.valueOf(skipOffset + 1);
            int numberWidth = fontRenderer.getStringWidth(resultNumber);

            // Previous button "<"
            String prevText = I18n.format("gui.structurescanner.prevButton");
            prevButtonW = fontRenderer.getStringWidth(prevText) + 8;
            prevButtonH = 12;
            prevButtonX = nextButtonX_local;
            prevButtonY = textY;
            prevButtonVisible = true;

            boolean prevHovered = isInBounds(mouseX, mouseY, prevButtonX, prevButtonY, prevButtonW, prevButtonH);
            boolean prevEnabled = skipOffset > 0;
            drawNavButton(prevButtonX, prevButtonY, prevButtonW, prevButtonH, prevText, prevHovered, prevEnabled);

            // Result number
            int numberX = prevButtonX + prevButtonW + 4;
            fontRenderer.drawString(resultNumber, numberX, textY + 2, 0xFFFFFF);

            // Next button ">"
            String nextText = I18n.format("gui.structurescanner.nextButton");
            nextButtonW = fontRenderer.getStringWidth(nextText) + 8;
            nextButtonH = 12;
            nextButtonX = numberX + numberWidth + 4;
            nextButtonY = textY;
            nextButtonVisible = true;

            boolean nextHovered = isInBounds(mouseX, mouseY, nextButtonX, nextButtonY, nextButtonW, nextButtonH);
            StructureLocation location = StructureSearchManager.getLastKnownLocation(selected);
            boolean nextEnabled = location == null || skipOffset < location.getTotalFound() - 1;
            drawNavButton(nextButtonX, nextButtonY, nextButtonW, nextButtonH, nextText, nextHovered, nextEnabled);

            // Blacklist button "X" (red) - only show if location is known
            int currentButtonX = nextButtonX + nextButtonW + buttonSpacing;

            if (location != null) {
                String blacklistText = "x";
                blacklistButtonW = fontRenderer.getStringWidth(blacklistText) + 8;
                blacklistButtonH = 12;
                blacklistButtonX = currentButtonX;
                blacklistButtonY = textY;
                blacklistButtonVisible = true;

                boolean blacklistHovered = isInBounds(mouseX, mouseY, blacklistButtonX, blacklistButtonY, blacklistButtonW, blacklistButtonH);
                drawDangerButton(blacklistButtonX, blacklistButtonY, blacklistButtonW, blacklistButtonH, blacklistText, blacklistHovered);

                currentButtonX = blacklistButtonX + blacklistButtonW + buttonSpacing;

                // Teleport button (blue) - only if space allows and location is known
                String teleportText = I18n.format("gui.structurescanner.teleportButton");
                int teleportWidth = fontRenderer.getStringWidth(teleportText) + 8;
                int panelEndX = panelX + panelW - 6;

                if (currentButtonX + teleportWidth <= panelEndX) {
                    teleportButtonW = teleportWidth;
                    teleportButtonH = 12;
                    teleportButtonX = currentButtonX;
                    teleportButtonY = textY;
                    teleportButtonVisible = true;

                    boolean teleportHovered = isInBounds(mouseX, mouseY, teleportButtonX, teleportButtonY, teleportButtonW, teleportButtonH);
                    boolean canTeleport = canPlayerTeleport();
                    drawSmallButton(teleportButtonX, teleportButtonY, teleportButtonW, teleportButtonH, teleportText, teleportHovered, canTeleport);
                }
            }

            textY += 16;

            // Show coordinates if location is known
            if (location != null) {
                BlockPos pos = location.getPosition();
                int coordsY = textY;
                int coordsTextWidth = textW;

                if (hasMapWaypointSupport()) {
                    String mapButtonText = I18n.format("gui.structurescanner.mapWaypointButton");

                    int buttonSpacingToCoords = 4;
                    mapButtonW = fontRenderer.getStringWidth(mapButtonText) + 8;
                    mapButtonH = 12;
                    mapButtonX = panelX + panelW - 6 - mapButtonW;
                    mapButtonY = coordsY;
                    mapButtonVisible = true;
                    coordsTextWidth = Math.max(60, mapButtonX - textX - buttonSpacingToCoords);

                    boolean mapHovered = isInBounds(mouseX, mouseY, mapButtonX, mapButtonY, mapButtonW, mapButtonH);
                    drawSmallButton(mapButtonX, mapButtonY, mapButtonW, mapButtonH, mapButtonText, mapHovered, true);
                }

                String coordsStr = formatCoordinates(pos, location.isYAgnostic(), coordsTextWidth);
                textY = drawElidedString(fontRenderer, coordsStr, textX, textY, 14, coordsTextWidth, 0xAAFFAA);
            }
        }
    }

    /**
     * Draws a 3D preview of the structure using actual block rendering.
     * Renders the structure as if viewed in a void world with perspective camera.
     */
    private void drawStructurePreview(int x, int y, int panelW, int panelH, int contentEndY) {
        // Calculate preview size and store in instance fields for click detection
        previewSize = Math.min(width/4, height/4);
        previewX = x;
        previewY = y;

        // Skip rendering if any item-related modal is open (to avoid GL state conflicts)
        boolean modalWithItemsVisible = (previewWindow != null && previewWindow.isVisible()) ||
                                        (blocksWindow != null && blocksWindow.isVisible()) ||
                                        (lootWindow != null && lootWindow.isVisible()) ||
                                        (entitiesWindow != null && entitiesWindow.isVisible());
        if (modalWithItemsVisible) {
            // Just draw the background placeholder
            Gui.drawRect(previewX - 1, previewY - 1, previewX + previewSize + 1, previewY + previewSize + 1, 0xFF333333);
            Gui.drawRect(previewX, previewY, previewX + previewSize, previewY + previewSize, 0xFF1A1A1A);

            return;
        }

        // Draw preview background
        Gui.drawRect(previewX - 1, previewY - 1, previewX + previewSize + 1, previewY + previewSize + 1, 0xFF333333);
        Gui.drawRect(previewX, previewY, previewX + previewSize, previewY + previewSize, 0xFF1A1A1A);

        if (selectedInfo == null) return;

        // Keep the renderer in sync when switching to a structure without preview data.
        if (selectedInfo.getPreviewSnapshot().isEmpty()) {
            if (lastRenderedStructure == null || !lastRenderedStructure.equals(selected)) {
                clearPreviewRenderer();
                lastRenderedStructure = selected;
            }

            drawPreviewStatus(I18n.format("gui.structurescanner.preview.unavailable"), 0x888888);
            return;
        }

        // Check if we need to rebuild the renderer for this structure
        boolean needsRebuild = (previewRenderer == null) ||
            (lastRenderedStructure == null) ||
            (!lastRenderedStructure.equals(selected));

        if (needsRebuild) {
            buildPreviewRenderer(selectedInfo);
            lastRenderedStructure = selected;
        }

        if (previewRenderer == null) {
            drawPreviewStatus(I18n.format("gui.structurescanner.preview.unavailable"), 0x888888);
            return;
        }

        if (!previewRenderer.isBuildReady()) {
            String text = I18n.format("gui.structurescanner.preview.loading");
            drawPreviewStatus(GuiPreviewWindow.getAnimatedLoadingText(text), 0xAAAAAA);
            return;
        }

        if (!previewRenderer.hasRenderableBlocks()) {
            drawPreviewStatus(I18n.format("gui.structurescanner.preview.unavailable"), 0x888888);
            return;
        }

        // Render the structure (rotation and camera handled internally)
        previewRenderer.setBackgroundColor(0xFF1A1A1A);
        previewRenderer.render(previewX, previewY, previewSize, previewSize);
    }

    private void drawPreviewStatus(String text, int color) {
        GuiPreviewWindow.drawCenteredPreviewStatus(fontRenderer, previewX, previewY, previewSize, previewSize, text, color);
    }

    /**
     * Builds the preview renderer with blocks from the structure layers.
     */
    private void buildPreviewRenderer(StructureInfo structureInfo) {
        clearPreviewRenderer();
        previewRenderer = StructurePreviewRenderer.createFromStructureInfo(structureInfo);
    }

    private void clearPreviewRenderer() {
        if (previewRenderer == null) return;

        previewRenderer.release();
        previewRenderer = null;
    }

    private void redrawPanelContentBackground(int panelX, int panelY, int panelW, int panelH, int contentStartY) {
        int fillStartY = Math.max(panelY + 1, contentStartY);
        int fillEndY = panelY + panelH - 1;

        if (fillStartY >= fillEndY) return;

        Gui.drawRect(panelX + 1, fillStartY, panelX + panelW - 1, fillEndY, 0x80000000);
    }

    /**
     * Restores a plain 2D GUI text state after the 3D preview renderer.
     * Some previews leave viewport, matrix, depth, or lightmap state behind.
     */
    private void resetPanelTextRenderState() {
        Minecraft minecraft = Minecraft.getMinecraft();

        GlStateManager.viewport(0, 0, minecraft.displayWidth, minecraft.displayHeight);
        minecraft.entityRenderer.setupOverlayRendering();
        GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.disableBlend();
        GlStateManager.enableTexture2D();
        GlStateManager.enableAlpha();

        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.disableTexture2D();
        GlStateManager.matrixMode(GL11.GL_TEXTURE);
        GlStateManager.loadIdentity();

        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.matrixMode(GL11.GL_TEXTURE);
        GlStateManager.loadIdentity();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.depthMask(true);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Formats coordinates for display, shortening if needed to fit width.
     * For y-agnostic locations, only shows X and Z.
     */
    private String formatCoordinates(BlockPos pos, boolean yAgnostic, int maxWidth) {
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();

        // Try full format first
        String fullFormat = yAgnostic
            ? I18n.format("gui.structurescanner.locate.xz", x, z)
            : I18n.format("gui.structurescanner.locate.xyz", x, y, z);

        if (fontRenderer.getStringWidth(fullFormat) <= maxWidth) return fullFormat;

        // Try compact format with decimal k (e.g., "1.2k")
        String xCompact = formatCompactCoord(x);
        String zCompact = formatCompactCoord(z);
        String compactFormat = yAgnostic
            ? I18n.format("gui.structurescanner.locate.xz", xCompact, zCompact)
            : I18n.format("gui.structurescanner.locate.xyz", xCompact, y, zCompact);

        if (fontRenderer.getStringWidth(compactFormat) <= maxWidth) return compactFormat;

        // Try minimal format without labels
        String yStr = String.valueOf(y);
        String sep = I18n.format("gui.structurescanner.separator");

        return yAgnostic
            ? String.join(sep, xCompact, zCompact)
            : String.join(sep, xCompact, yStr, zCompact);
    }

    /**
     * Formats a coordinate value in compact form (e.g., 1234 -> "1.2k", 12345 -> "12k").
     */
    private String formatCompactCoord(int value) {
        int absValue = Math.abs(value);
        if (absValue < 1000) return String.valueOf(value);

        String k = I18n.format("gui.structurescanner.k");
        if (absValue < 10000) return String.format("%.1f%s", value / 1000.0, k);

        return String.format("%d%s", value / 1000, k);
    }

    private void drawButton(int x, int y, int w, int h, String text, boolean hovered) {
        int bgColor = hovered ? 0x60FFFFFF : 0x40FFFFFF;
        int textColor = hovered ? 0xFFFFAA : 0xCCCCCC;

        Gui.drawRect(x, y, x + w, y + h, bgColor);
        fontRenderer.drawString(text, x + 4, y + 2, textColor);
    }

    private void drawNavButton(int x, int y, int w, int h, String text, boolean hovered, boolean enabled) {
        int bgColor;
        int textColor;

        if (!enabled) {
            bgColor = 0x20FFFFFF;
            textColor = 0x666666;
        } else if (hovered) {
            bgColor = 0x60FFFFFF;
            textColor = 0xFFFFAA;
        } else {
            bgColor = 0x40FFFFFF;
            textColor = 0xCCCCCC;
        }

        Gui.drawRect(x, y, x + w, y + h, bgColor);
        fontRenderer.drawString(text, x + 4, y + 2, textColor);
    }

    private void drawDangerButton(int x, int y, int w, int h, String text, boolean hovered) {
        int bgColor = hovered ? 0xFFE81123 : 0xC0C42B1C;
        int textColor = 0xFFFFFF;

        Gui.drawRect(x, y, x + w, y + h, bgColor);
        fontRenderer.drawString(text, x + 4, y + 1, textColor);
    }

    private void drawSmallButton(int x, int y, int w, int h, String text, boolean hovered, boolean enabled) {
        int bgColor;
        int textColor;

        if (!enabled) {
            bgColor = 0x40223355;
            textColor = 0x667799;
        } else if (hovered) {
            bgColor = 0x805599FF;
            textColor = 0xFFFFFF;
        } else {
            bgColor = 0x603366AA;
            textColor = 0xAADDFF;
        }

        Gui.drawRect(x, y, x + w, y + h, bgColor);
        fontRenderer.drawString(text, x + 4, y + 2, textColor);
    }

    private boolean canPlayerTeleport() {
        Minecraft mc = Minecraft.getMinecraft();

        // permissionLevel 2+ allows teleport
        if (mc.player != null) return mc.player.canUseCommand(2, "tp");

        return false;
    }

    private void showBlacklistConfirmation() {
        if (selected == null) return;

        StructureLocation location = StructureSearchManager.getLastKnownLocation(selected);
        if (location == null) return;

        String name = selectedInfo != null ? ClientTextResolver.resolve(selectedInfo.getDisplayName()) : selected.getPath();
        String title = I18n.format("gui.structurescanner.blacklist.title", name);
        String message = I18n.format("gui.structurescanner.blacklist.message");

        // If title would make dialog too wide, use fallback name
        int maxDialogWidth = (int)(width * 0.9);
        int titleWidth = fontRenderer.getStringWidth(title) + 20; // 20 for padding
        if (titleWidth > maxDialogWidth) {
            String fallbackName = I18n.format("gui.structurescanner.blacklist.titleFallback");
            title = I18n.format("gui.structurescanner.blacklist.title", fallbackName);
            title = fontRenderer.trimStringToWidth(title, maxDialogWidth - 20);
        }

        ResourceLocation structureId = selected;
        confirmDialog = new GuiConfirmDialog(title, message, () -> {
            if (mc.world != null) {
                long worldId = WorldUtils.getWorldIdentifier();
                StructureSearchManager.blacklistCurrentLocation(structureId, worldId);
            }
        });
        confirmDialog.show();
    }

    private void teleportToLocation() {
        if (!canPlayerTeleport()) return;
        if (selected == null) return;
        if (mc.world == null) return;

        StructureLocation location = StructureSearchManager.getLastKnownLocation(selected);
        if (location == null) return;

        BlockPos pos = location.getPosition();

        // For y-agnostic locations, start search from Y=64 (typical overworld surface)
        // For known Y locations, use the structure Y as starting point
        int startY = location.isYAgnostic() ? 64 : pos.getY();

        // Recurrent Complex destinations only: the server populates the
        // destination chunk first and lands bottom-up inside the structure.
        // Other providers (Pillar, vanilla, ...) keep the legacy search — their
        // structures may be underground or floating, where the bottom-up
        // heuristic does not apply.
        boolean fromStructure = !location.isYAgnostic()
                && StructureProviderRegistry.getProviderForStructure(selected)
                        instanceof RecurrentComplexStructureProvider;

        NetworkHandler.INSTANCE.sendToServer(new PacketRequestSafeTeleport(
                pos.getX(), pos.getZ(), startY, fromStructure));
    }

    private void openMapWaypoint() {
        if (selected == null || mc.world == null) return;

        StructureLocation location = StructureSearchManager.getLastKnownLocation(selected);
        if (location == null) return;

        BlockPos waypointPos = location.getPosition();
        int dimensionId = mc.world.provider.getDimension();
        int waypointColor = StructureSearchManager.getColor(selected);

        String waypointName = selectedInfo != null
            ? ClientTextResolver.resolve(selectedInfo.getDisplayName())
            : selected.getPath();

        boolean opened = JourneyMapIntegration.openWaypointEditor(
            waypointName,
            waypointPos,
            dimensionId,
            waypointColor,
            location.isYAgnostic());

        if (!opened) {
            opened = VoxelMapIntegration.addWaypoint(
                waypointName,
                waypointPos,
                dimensionId,
                waypointColor,
                location.isYAgnostic());
        }

        if (!opened) {
            opened = XaeroMinimapIntegration.addWaypoint(
                waypointName,
                waypointPos,
                waypointColor,
                location.isYAgnostic());
        }

        if (!opened) {
            mc.player.sendMessage(new TextComponentString(
                I18n.format("gui.structurescanner.mapWaypointError")));
        }
    }

    private int drawElidedString(FontRenderer renderer, String text, int x, int y, int lineHeight, int maxWidth, int color) {
        if (y + lineHeight > panelMaxY) return y;

        String elided = renderer.trimStringToWidth(text, maxWidth - renderer.getStringWidth(""));
        if (!elided.equals(text)) elided += "...";

        renderer.drawString(elided, x, y, color);

        return y + lineHeight;
    }

    private void drawBiomeTooltip(int mouseX, int mouseY) {
        if (tooltipBiomes == null || tooltipBiomes.isEmpty()) return;
        if (mouseX < tooltipBiomesLabelX || mouseX > tooltipBiomesLabelX + tooltipBiomesLabelW) return;
        if (mouseY < tooltipBiomesLabelY || mouseY > tooltipBiomesLabelY + 12) return;

        drawMultiColumnTooltip(mouseX, mouseY, tooltipBiomes);
    }

    private void drawDimensionTooltip(int mouseX, int mouseY) {
        if (tooltipDimensions == null || tooltipDimensions.isEmpty()) return;
        if (mouseX < tooltipDimensionsLabelX || mouseX > tooltipDimensionsLabelX + tooltipDimensionsLabelW) return;
        if (mouseY < tooltipDimensionsLabelY || mouseY > tooltipDimensionsLabelY + 12) return;

        drawMultiColumnTooltip(mouseX, mouseY, tooltipDimensions);
    }

    private void drawSmallPreviewTooltip(int mouseX, int mouseY) {
        // Skip tooltip if preview modal is open, as we already show the full preview there
        if (previewWindow != null && previewWindow.isVisible()) return;

        if (selectedInfo == null || selectedInfo.getPreviewSnapshot().isEmpty()) return;
        if (mouseX < previewX || mouseX > previewX + previewSize) return;
        if (mouseY < previewY || mouseY > previewY + previewSize) return;

        List<String> lines = Collections.singletonList(I18n.format("gui.structurescanner.previewTooltip"));
        drawMultiColumnTooltip(mouseX, mouseY, lines);
    }

    private void drawMapTooltip(int mouseX, int mouseY) {
        if (!mapButtonVisible) return;
        if (!isInBounds(mouseX, mouseY, mapButtonX, mapButtonY, mapButtonW, mapButtonH)) return;

        List<String> lines = Collections.singletonList(I18n.format("gui.structurescanner.mapWaypointTooltip"));
        drawMultiColumnTooltip(mouseX, mouseY, lines);
    }

    @Nullable
    private Integer getCurrentDimensionId() {
        if (mc == null || mc.world == null) return null;

        return mc.world.provider.getDimension();
    }

    private void drawMultiColumnTooltip(int mouseX, int mouseY, List<String> items) {
        if (items.isEmpty()) return;

        boolean preferRight = mouseX < width / 2;
        int tooltipY = Math.max(0, mouseY - TOOLTIP_VERTICAL_OFFSET);
        int downRows = Math.max(1, (height - tooltipY - TOOLTIP_PADDING * 2) / TOOLTIP_ROW_HEIGHT);
        TooltipLayout layout = buildTooltipLayout(items, downRows);

        if (layout.tooltipWidth > getPreferredTooltipWidth(mouseX, preferRight)) {
            int expandedRows = Math.max(1, (height - TOOLTIP_PADDING * 2) / TOOLTIP_ROW_HEIGHT);
            layout = buildTooltipLayout(items, expandedRows);
        }

        int tooltipX = getTooltipX(mouseX, layout.tooltipWidth, preferRight);
        if (tooltipY + layout.tooltipHeight > height) tooltipY = Math.max(0, height - layout.tooltipHeight);

        // Draw background
        int bgColor = 0xF0100010;
        int borderLight = 0x505000FF;
        int borderDark = 0x5028007F;
        Gui.drawRect(tooltipX - 1, tooltipY - 1, tooltipX + layout.tooltipWidth + 1, tooltipY + layout.tooltipHeight + 1, bgColor);
        Gui.drawRect(tooltipX, tooltipY, tooltipX + layout.tooltipWidth, tooltipY + 1, borderLight);
        Gui.drawRect(tooltipX, tooltipY + layout.tooltipHeight - 1, tooltipX + layout.tooltipWidth, tooltipY + layout.tooltipHeight, borderDark);
        Gui.drawRect(tooltipX - 1, tooltipY, tooltipX, tooltipY + layout.tooltipHeight, borderLight);
        Gui.drawRect(tooltipX + layout.tooltipWidth, tooltipY, tooltipX + layout.tooltipWidth + 1, tooltipY + layout.tooltipHeight, borderDark);

        // Draw items in columns
        int textY = tooltipY + TOOLTIP_PADDING;
        int colX = tooltipX + TOOLTIP_PADDING;
        for (int col = 0; col < layout.columnWidths.length; col++) {
            int startIdx = col * layout.itemsPerColumn;
            int endIdx = Math.min(startIdx + layout.itemsPerColumn, items.size());

            for (int i = startIdx; i < endIdx; i++) {
                fontRenderer.drawStringWithShadow(items.get(i), colX,
                    textY + (i - startIdx) * TOOLTIP_ROW_HEIGHT, 0xDDDDDD);
            }

            colX += layout.columnWidths[col] + TOOLTIP_COLUMN_SPACING;
        }
    }

    private TooltipLayout buildTooltipLayout(List<String> items, int maxItemsPerColumn) {
        int itemsPerColumn = Math.max(1, Math.min(items.size(), maxItemsPerColumn));
        int numColumns = (items.size() + itemsPerColumn - 1) / itemsPerColumn;
        int[] columnWidths = new int[numColumns];

        for (int i = 0; i < items.size(); i++) {
            int col = i / itemsPerColumn;
            int itemWidth = fontRenderer.getStringWidth(items.get(i));
            if (itemWidth > columnWidths[col]) columnWidths[col] = itemWidth;
        }

        int totalWidth = 0;
        for (int i = 0; i < numColumns; i++) {
            totalWidth += columnWidths[i];
            if (i < numColumns - 1) totalWidth += TOOLTIP_COLUMN_SPACING;
        }

        int tooltipWidth = totalWidth + TOOLTIP_PADDING * 2;
        int tooltipHeight = Math.min(itemsPerColumn, items.size()) * TOOLTIP_ROW_HEIGHT + TOOLTIP_PADDING * 2;

        return new TooltipLayout(itemsPerColumn, columnWidths, tooltipWidth, tooltipHeight);
    }

    private int getPreferredTooltipWidth(int mouseX, boolean preferRight) {
        if (preferRight) return Math.max(0, width - mouseX - TOOLTIP_RIGHT_OFFSET);

        return Math.max(0, mouseX - TOOLTIP_LEFT_OFFSET);
    }

    private int getTooltipX(int mouseX, int tooltipWidth, boolean preferRight) {
        int tooltipX = preferRight ? mouseX + TOOLTIP_RIGHT_OFFSET : mouseX - tooltipWidth - TOOLTIP_LEFT_OFFSET;

        if (tooltipX < 0) tooltipX = 0;
        if (tooltipX + tooltipWidth > width) tooltipX = Math.max(0, width - tooltipWidth);

        return tooltipX;
    }

    private static class TooltipLayout {
        private final int itemsPerColumn;
        private final int[] columnWidths;
        private final int tooltipWidth;
        private final int tooltipHeight;

        private TooltipLayout(int itemsPerColumn, int[] columnWidths, int tooltipWidth, int tooltipHeight) {
            this.itemsPerColumn = itemsPerColumn;
            this.columnWidths = columnWidths;
            this.tooltipWidth = tooltipWidth;
            this.tooltipHeight = tooltipHeight;
        }
    }

    /**
     * Structure list widget with filtering and scrolling.
     */
    static class StructureListWidget {
        private final int x, y, width, height;
        private final FontRenderer font;
        private final GuiStructureScanner parent;
        private final int entryHeight = 14;
        private final int scrollbarWidth = 6;

        private List<ResourceLocation> allStructures;
        private List<ResourceLocation> filteredStructures;
        private String filter = "";
        private int scrollRow = 0;
        private boolean isDraggingList = false;
        private boolean isDraggingScrollbar = false;
        private int dragStartY;
        private int dragStartScrollRow;
        private int scrollbarDragOffsetY;
        @Nullable
        private Integer lastDimensionId;
        private boolean lastShowNonSearchable;
        private boolean lastShowCurrentDimensionOnly;
        private boolean filterContextInitialized = false;

        public StructureListWidget(int x, int y, int width, int height, FontRenderer font, GuiStructureScanner parent) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.font = font;
            this.parent = parent;
            refreshStructures();
        }

        private void refreshStructures() {
            allStructures = StructureProviderRegistry.getAllStructureIds();
            applyFilter();
        }

        public void setFilter(String filter) {
            if (!this.filter.equals(filter)) {
                this.filter = filter.toLowerCase();
                applyFilter();
            }
        }

        public void refreshVisibilityFilters() {
            Integer currentDimensionId = parent.getCurrentDimensionId();

            if (filterContextInitialized
                    && lastShowNonSearchable == ClientSettings.showNonSearchable
                    && lastShowCurrentDimensionOnly == ClientSettings.showCurrentDimensionOnly
                    && Objects.equals(lastDimensionId, currentDimensionId)) {
                return;
            }

            applyFilter();
        }

        private void applyFilter() {
            filteredStructures = new ArrayList<>();
            Integer currentDimensionId = parent.getCurrentDimensionId();

            for (ResourceLocation id : allStructures) {
                if (!parent.shouldShowInList(id, currentDimensionId)) continue;

                // Match against ID
                if (filter.isEmpty() ||
                    id.toString().toLowerCase().contains(filter) ||
                    id.getPath().toLowerCase().contains(filter)) {
                    filteredStructures.add(id);

                    continue;
                }

                // Also match against localized name
                StructureInfo info = StructureProviderRegistry.getStructureInfo(id);
                if (info != null) {
                    String localizedName = ClientTextResolver.resolve(info.getDisplayName()).toLowerCase();
                    if (localizedName.contains(filter)) filteredStructures.add(id);
                }
            }

            // Sort: tracked structures first, then alphabetically by display name
            filteredStructures.sort((a, b) -> {
                boolean aTracked = StructureSearchManager.isTracked(a);
                boolean bTracked = StructureSearchManager.isTracked(b);

                // Tracked structures come first
                if (aTracked != bTracked) return aTracked ? -1 : 1;

                // Then sort alphabetically by display name
                String aName = getDisplayName(a);
                String bName = getDisplayName(b);

                return aName.compareToIgnoreCase(bName);
            });

            // Clamp scroll
            setScrollRow(scrollRow);

            lastDimensionId = currentDimensionId;
            lastShowNonSearchable = ClientSettings.showNonSearchable;
            lastShowCurrentDimensionOnly = ClientSettings.showCurrentDimensionOnly;
            filterContextInitialized = true;
        }

        private String getDisplayName(ResourceLocation id) {
            if (ClientSettings.i18nNames) {
                StructureInfo info = StructureProviderRegistry.getStructureInfo(id);

                return info != null ? ClientTextResolver.resolve(info.getDisplayName()) : id.getPath();
            }

            return id.toString();
        }

        private int getVisibleRowCount() {
            return Math.max(1, height / entryHeight);
        }

        private int getMaxScrollRow() {
            return Math.max(0, filteredStructures.size() - getVisibleRowCount());
        }

        private int getScrollOffsetPixels() {
            return scrollRow * entryHeight;
        }

        private void setScrollRow(int newScrollRow) {
            scrollRow = Math.max(0, Math.min(newScrollRow, getMaxScrollRow()));
        }

        private boolean hasScrollbar() {
            return getMaxScrollRow() > 0;
        }

        private int getScrollbarX() {
            return x + width - scrollbarWidth;
        }

        private int getScrollbarThumbHeight() {
            int totalRows = filteredStructures.size();
            if (totalRows == 0) return height;

            return Math.max(20, Math.round((float) getVisibleRowCount() / totalRows * height));
        }

        private int getScrollbarThumbY() {
            int maxScrollRow = getMaxScrollRow();

            if (maxScrollRow <= 0) return y;

            int thumbHeight = getScrollbarThumbHeight();

            return y + Math.round((float) scrollRow / maxScrollRow * (height - thumbHeight));
        }

        private boolean isMouseOverScrollbar(int mouseX, int mouseY) {
            if (!hasScrollbar()) return false;

            return mouseX >= getScrollbarX()
                    && mouseX <= x + width
                    && mouseY >= y
                    && mouseY <= y + height;
        }

        private void setScrollFromScrollbar(int thumbY) {
            int thumbHeight = getScrollbarThumbHeight();
            int trackHeight = height - thumbHeight;

            if (trackHeight <= 0) {
                setScrollRow(0);

                return;
            }

            int clampedThumbY = Math.max(y, Math.min(thumbY, y + trackHeight));
            int maxScrollRow = getMaxScrollRow();
            int newScrollRow = Math.round((float) (clampedThumbY - y) / trackHeight * maxScrollRow);

            setScrollRow(newScrollRow);
        }

        private void scrollByRows(int rowDelta) {
            if (rowDelta == 0) return;

            setScrollRow(scrollRow + rowDelta);
        }

        public void handleScroll(int wheel) {
            if (wheel == 0) return;

            scrollByRows(wheel > 0 ? -1 : 1);
        }

        public void handleClick(int mouseX, int mouseY) {
            if (mouseX < x || mouseX > x + width || mouseY < y || mouseY > y + height) return;

            if (isMouseOverScrollbar(mouseX, mouseY)) {
                int thumbY = getScrollbarThumbY();
                int thumbHeight = getScrollbarThumbHeight();

                isDraggingScrollbar = true;

                if (mouseY < thumbY || mouseY > thumbY + thumbHeight) {
                    scrollbarDragOffsetY = thumbHeight / 2;
                    setScrollFromScrollbar(mouseY - scrollbarDragOffsetY);
                } else {
                    scrollbarDragOffsetY = mouseY - thumbY;
                }

                return;
            }

            int relativeY = mouseY - y + getScrollOffsetPixels();
            int index = relativeY / entryHeight;

            if (index >= 0 && index < filteredStructures.size()) {
                ResourceLocation clickedId = filteredStructures.get(index);
                long currentTime = System.currentTimeMillis();

                // Check for double-click
                if (clickedId.equals(parent.lastClickId) &&
                    (currentTime - parent.lastClickTime) < DOUBLE_CLICK_TIME) {
                    // Double-click: toggle searching
                    if (StructureProviderRegistry.canBeSearched(clickedId, parent.getCurrentDimensionId())
                            && SimpleStructureScannerConfig.isStructureAllowed(clickedId.toString())) {
                        StructureSearchManager.toggleTracking(clickedId);
                        applyFilter(); // Re-sort to move tracked items to top
                    }
                    parent.lastClickTime = 0L;
                    parent.lastClickId = null;
                } else {
                    // Single click: select
                    parent.selectStructure(clickedId);
                    parent.lastClickTime = currentTime;
                    parent.lastClickId = clickedId;
                }
            }

            isDraggingList = true;
            dragStartY = mouseY;
            dragStartScrollRow = scrollRow;
        }

        public void handleDrag(int mouseX, int mouseY) {
            if (isDraggingScrollbar) {
                setScrollFromScrollbar(mouseY - scrollbarDragOffsetY);

                return;
            }

            if (!isDraggingList) return;

            int deltaRows = (dragStartY - mouseY) / entryHeight;

            setScrollRow(dragStartScrollRow + deltaRows);
        }

        public void handleRelease() {
            isDraggingList = false;
            isDraggingScrollbar = false;
        }

        public boolean handleKey(int keyCode) {
            if (keyCode == Keyboard.KEY_UP || keyCode == Keyboard.KEY_DOWN) {
                int currentIndex = parent.selected != null ? filteredStructures.indexOf(parent.selected) : -1;

                if (keyCode == Keyboard.KEY_UP && currentIndex > 0) {
                    parent.selectStructure(filteredStructures.get(currentIndex - 1));
                    ensureVisible(currentIndex - 1);

                    return true;
                } else if (keyCode == Keyboard.KEY_DOWN && currentIndex < filteredStructures.size() - 1) {
                    parent.selectStructure(filteredStructures.get(currentIndex + 1));
                    ensureVisible(currentIndex + 1);

                    return true;
                }
            }

            return false;
        }

        private void ensureVisible(int index) {
            if (index < scrollRow) {
                setScrollRow(index);

                return;
            }

            int lastVisibleRow = scrollRow + getVisibleRowCount() - 1;
            if (index <= lastVisibleRow) return;

            setScrollRow(index - getVisibleRowCount() + 1);
        }

        public void draw(int mouseX, int mouseY) {
            Gui.drawRect(x, y, x + width, y + height, 0x80000000);

            int scrollOffsetPixels = getScrollOffsetPixels();
            int visibleStart = scrollRow;
            int visibleEnd = Math.min(filteredStructures.size(), visibleStart + getVisibleRowCount() + 1);

            for (int i = visibleStart; i < visibleEnd; i++) {
                int entryY = y + (i * entryHeight) - scrollOffsetPixels;
                if (entryY + entryHeight < y || entryY > y + height) continue;

                ResourceLocation id = filteredStructures.get(i);
                boolean isSelected = id.equals(parent.selected);
                boolean isTracked = StructureSearchManager.isTracked(id);
                boolean isHovered = mouseX >= x && mouseX <= x + width &&
                                   mouseY >= entryY && mouseY <= entryY + entryHeight;

                // Draw background
                if (isSelected) {
                    Gui.drawRect(x, entryY, x + width, entryY + entryHeight, 0x60FFFFFF);
                } else if (isHovered) {
                    Gui.drawRect(x, entryY, x + width, entryY + entryHeight, 0x30FFFFFF);
                }

                // Draw searching star indicator
                int textStartX = x + 3;
                if (isTracked) {
                    int color = StructureSearchManager.getColor(id);
                    drawStar(x + 6, entryY + entryHeight / 2, 4, color | 0xFF000000);
                    textStartX = x + 14;
                }

                // Draw text - use localized name if i18n is enabled
                String displayName = getDisplayName(id);

                int availableWidth = getScrollbarX() - textStartX - 2;
                if (!hasScrollbar()) availableWidth = width - (textStartX - x) - 3;

                String elidedName = font.trimStringToWidth(displayName, availableWidth);
                if (!elidedName.equals(displayName)) elidedName += "...";

                boolean canSearch = StructureProviderRegistry.canBeSearched(id, parent.getCurrentDimensionId());
                int textColor = isSelected ? 0xFFFFFF : (isHovered ? 0xFFFFAA : 0xCCCCCC);
                if (!canSearch) {
                    // Dim the color by reducing brightness
                    int r = (int)(((textColor >> 16) & 0xFF) / 1.5);
                    int g = (int)(((textColor >> 8) & 0xFF) / 1.5);
                    int b = (int)((textColor & 0xFF) / 1.5);
                    textColor = (r << 16) | (g << 8) | b;
                }

                font.drawString(elidedName, textStartX, entryY + 3, textColor);
            }

            // Draw scrollbar if needed
            if (hasScrollbar()) {
                int scrollbarX = getScrollbarX();
                int scrollbarH = getScrollbarThumbHeight();
                int scrollbarY = getScrollbarThumbY();

                Gui.drawRect(scrollbarX, y, x + width, y + height, 0x40FFFFFF);
                Gui.drawRect(scrollbarX, scrollbarY, x + width, scrollbarY + scrollbarH, 0xA0FFFFFF);
            }
        }

        /**
         * Draws a 5-pointed star for searching indicator.
         */
        private void drawStar(float centerX, float centerY, float radius, int color) {
            float a = ((color >> 24) & 0xFF) / 255.0f;
            float r = ((color >> 16) & 0xFF) / 255.0f;
            float g = ((color >> 8) & 0xFF) / 255.0f;
            float b = (color & 0xFF) / 255.0f;

            float innerRadius = radius * 0.4f;
            float[] outerAngles = new float[5];
            float[] innerAngles = new float[5];

            for (int i = 0; i < 5; i++) {
                outerAngles[i] = (float) (Math.PI / 2 + i * 2 * Math.PI / 5);
                innerAngles[i] = (float) (Math.PI / 2 + Math.PI / 5 + i * 2 * Math.PI / 5);
            }

            GL11.glPushMatrix();
            GlStateManager.disableTexture2D();
            GlStateManager.enableBlend();

            Tessellator tessellator = Tessellator.getInstance();
            BufferBuilder buffer = tessellator.getBuffer();

            buffer.begin(GL11.GL_TRIANGLE_FAN, DefaultVertexFormats.POSITION_COLOR);
            buffer.pos(centerX, centerY, 0).color(r, g, b, a).endVertex();

            for (int i = 0; i < 5; i++) {
                float ox = centerX + (float) Math.cos(outerAngles[i]) * radius;
                float oy = centerY - (float) Math.sin(outerAngles[i]) * radius;
                float ix = centerX + (float) Math.cos(innerAngles[i]) * innerRadius;
                float iy = centerY - (float) Math.sin(innerAngles[i]) * innerRadius;

                buffer.pos(ox, oy, 0).color(r, g, b, a).endVertex();
                buffer.pos(ix, iy, 0).color(r, g, b, a).endVertex();
            }

            // Close the star
            float ox = centerX + (float) Math.cos(outerAngles[0]) * radius;
            float oy = centerY - (float) Math.sin(outerAngles[0]) * radius;
            buffer.pos(ox, oy, 0).color(r, g, b, a).endVertex();

            tessellator.draw();

            GlStateManager.disableBlend();
            GlStateManager.enableTexture2D();
            GL11.glPopMatrix();
        }
    }
}
