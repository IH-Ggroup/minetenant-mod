package com.minetenant.minetenantclient.gui;

import org.lwjgl.glfw.GLFW;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;

import fi.dy.masa.malilib.gui.BaseScreen;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.render.GuiContext;
import fi.dy.masa.malilib.util.StringUtils;

import com.minetenant.minetenantclient.purchase.PurchaseAction;
import com.minetenant.minetenantclient.purchase.PurchaseResultState;
import com.minetenant.minetenantclient.purchase.PurchaseResultViewModel;

/**
 * 購入結果画面。結果の見出しと短い説明、次の操作のボタンを出す。
 * 操作の受け付けと二重通知の防止は PurchaseResultState に任せ、ここでは描画とボタン操作だけを担当する。
 * 主操作が一覧へ戻る以外のときは、「一覧へ戻る」も並べる。Enterで主操作、Escで一覧へ戻る。
 */
public class PurchaseResultGui extends BaseScreen {

    private static final int BUTTON_WIDTH = 130;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_GAP = 8;
    private static final int LINE_HEIGHT = 12;

    private static final int COLOR_TITLE = 0xFFFFFFFF;
    private static final int COLOR_SUCCESS = 0xFF55FF55;
    private static final int COLOR_ERROR = 0xFFFF5555;
    private static final int COLOR_WARN = 0xFFFFD27F;
    private static final int COLOR_HINT = 0xFFAAAAAA;

    private final PurchaseResultState state;

    public PurchaseResultGui(Screen parent, PurchaseResultState state) {
        this.state = state;
        this.setTitle(StringUtils.translate("minetenantclient.gui.title.purchase_result"));
        this.setParent(parent);
    }

    public PurchaseResultState state() {
        return this.state;
    }

    @Override
    public void initGui() {
        super.initGui();

        this.clearElements();

        PurchaseAction primary = this.state.viewModel().primaryAction();
        boolean hasSecondary = primary != PurchaseAction.BACK_TO_LIST;
        int count = hasSecondary ? 2 : 1;
        int totalWidth = BUTTON_WIDTH * count + BUTTON_GAP * (count - 1);
        int x = this.getScreenWidth() / 2 - totalWidth / 2;
        int y = this.getScreenHeight() / 2 + 28;

        ButtonGeneric primaryButton = new ButtonGeneric(x, y, BUTTON_WIDTH, BUTTON_HEIGHT,
                StringUtils.translate(labelKey(primary)));
        this.addButton(primaryButton, (btn, mouseButton) -> this.state.activatePrimary());

        if (hasSecondary) {
            ButtonGeneric backButton = new ButtonGeneric(x + BUTTON_WIDTH + BUTTON_GAP, y, BUTTON_WIDTH,
                    BUTTON_HEIGHT, StringUtils.translate(labelKey(PurchaseAction.BACK_TO_LIST)));
            this.addButton(backButton, (btn, mouseButton) -> this.state.close());
        }
    }

    private static String labelKey(PurchaseAction action) {
        return switch (action) {
            case BACK_TO_LIST -> "minetenantclient.gui.button.purchase_result.back_to_list";
            case LINK_ACCOUNT -> "minetenantclient.gui.button.purchase_result.link_account";
            case RECHECK -> "minetenantclient.gui.button.purchase_result.recheck";
        };
    }

    @Override
    public void drawContents(GuiContext context, int mouseX, int mouseY, float partialTicks) {
        super.drawContents(context, mouseX, mouseY, partialTicks);

        PurchaseResultViewModel vm = this.state.viewModel();
        int centerX = this.getScreenWidth() / 2;
        int y = this.getScreenHeight() / 2 - 24;

        this.drawCentered(context, StringUtils.translate(vm.titleKey()), centerX, y, this.titleColor(vm));
        this.drawCentered(context, StringUtils.translate(vm.messageKey()), centerX, y + LINE_HEIGHT + 8, COLOR_HINT);

        // 取引IDは成功のときだけ state が持つ
        this.state.transactionId().ifPresent(id -> this.drawCentered(context,
                StringUtils.translate("minetenantclient.gui.purchase_result.transaction_id", id), centerX,
                this.getScreenHeight() / 2 + 8, COLOR_HINT));
    }

    private int titleColor(PurchaseResultViewModel vm) {
        return switch (vm.outcome()) {
            case SUCCESS -> COLOR_SUCCESS;
            case SOLD, SELF_PURCHASE, NOT_PURCHASED, COMMUNICATION_FAILED -> COLOR_ERROR;
            case NOT_LINKED, UNKNOWN -> COLOR_WARN;
        };
    }

    private void drawCentered(GuiContext context, String text, int centerX, int y, int color) {
        this.drawStringWithShadow(context, text, centerX - this.getStringWidth(text) / 2, y, color);
    }

    @Override
    public boolean onKeyTyped(KeyInput input) {
        int key = input.key();

        if (key == GLFW.GLFW_KEY_ESCAPE) {
            this.state.close();
            return true;
        }

        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            this.state.activatePrimary();
            return true;
        }

        return super.onKeyTyped(input);
    }
}
