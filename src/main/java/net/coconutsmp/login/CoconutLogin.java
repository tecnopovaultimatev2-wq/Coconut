package net.coconutsmp.login;

import com.destroystokyo.paper.event.player.PlayerConnectionCloseEvent;
import io.papermc.paper.connection.PlayerCommonConnection;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.dialog.DialogLike;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class CoconutLogin extends JavaPlugin implements Listener {

    private static final Key OK = Key.key("coconutlogin:ok");
    private static final Key CANCEL = Key.key("coconutlogin:cancel");

    private static final int GRADIENT_FROM = 0x8B5A2B;
    private static final int GRADIENT_TO = 0xE1C4A2;

    private final Map<UUID, CompletableFuture<DialogResponseView>> waiting = new ConcurrentHashMap<>();
    private final SimpleDateFormat logFormat = new SimpleDateFormat("yyyy-MM-dd hh:mm a");

    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
        getServer().getPluginManager().registerEvents(this, (Plugin) this);
        getLogger().info("CoconutSMP Login enabled.");
    }

    @EventHandler
    public void onConfigure(AsyncPlayerConnectionConfigureEvent event) {
        PlayerConfigurationConnection c = event.getConnection();
        UUID id = c.getProfile().getId();
        String displayName = c.getProfile().getName();
        String path = "users." + displayName.toLowerCase(Locale.ROOT);

        CompletableFuture<DialogResponseView> future = new CompletableFuture<>();
        if (waiting.putIfAbsent(id, future) != null) {
            kick(c, "This name is already logging in.");
            return;
        }

        try {
            String message = "Enter your details";
            for (int tries = 0; tries < 3; tries++) {
                String saved;
                synchronized (this) {
                    saved = getConfig().getString(path);
                }

                c.getAudience().showDialog((DialogLike) screen(saved == null, message));
                DialogResponseView view = future.get(60L, TimeUnit.SECONDS);
                if (view == null) {
                    kick(c, "Login cancelled.");
                    return;
                }

                future = new CompletableFuture<>();
                waiting.put(id, future);

                String pass = view.getText("pass");
                if (pass == null) pass = "";

                if (saved == null) {
                    if (pass.length() < 6) {
                        message = "Use at least 6 characters";
                        continue;
                    }
                    if (!pass.equals(view.getText("confirm"))) {
                        message = "Passwords do not match";
                        continue;
                    }
                    byte[] salt = new byte[16];
                    new SecureRandom().nextBytes(salt);
                    String value = Base64.getEncoder().encodeToString(salt) + ":"
                            + Base64.getEncoder().encodeToString(hash(pass, salt));
                    synchronized (this) {
                        getConfig().set(path, value);
                        saveConfig();
                    }
                    logActivity(displayName + " registered a new account.");
                    return;
                }

                String[] parts = saved.split(":");
                byte[] salt = Base64.getDecoder().decode(parts[0]);
                byte[] real = Base64.getDecoder().decode(parts[1]);
                if (MessageDigest.isEqual(real, hash(pass, salt))) {
                    logActivity(displayName + " logged in.");
                    return;
                }
                logActivity(displayName + " entered a wrong password.");
                message = "Wrong password";
            }
            kick(c, "Too many attempts.");
        } catch (Exception e) {
            kick(c, "Login failed or timed out.");
        } finally {
            waiting.remove(id);
            c.getAudience().closeDialog();
        }
    }

    private Dialog screen(boolean register, String message) {
        ArrayList<DialogInput> inputs = new ArrayList<>();
        inputs.add(input("pass", register ? "Make password" : "Password"));
        if (register) {
            inputs.add(input("confirm", "Confirm password"));
        }

        return Dialog.create(b -> ((DialogRegistryEntry.Builder) b.empty()).base(
                DialogBase.builder(gradient("COCONUTSMP LOGIN"))
                        .canCloseWithEscape(false)
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("🌴 " + message, TextColor.color(0xC7A47E)))))
                        .inputs(inputs)
                        .build())
                .type(DialogType.confirmation(
                        button("Cancel", CANCEL, 0xFF5555),
                        button(register ? "Register" : "Login", OK, 0x55FF55))));
    }

    private Component gradient(String text) {
        Component result = Component.empty();
        int len = text.length();
        int fr = (GRADIENT_FROM >> 16) & 0xFF, fg = (GRADIENT_FROM >> 8) & 0xFF, fb = GRADIENT_FROM & 0xFF;
        int tr = (GRADIENT_TO >> 16) & 0xFF, tg = (GRADIENT_TO >> 8) & 0xFF, tb = GRADIENT_TO & 0xFF;
        for (int i = 0; i < len; i++) {
            double ratio = (len == 1) ? 0 : (double) i / (len - 1);
            int r = (int) (fr + (tr - fr) * ratio);
            int g = (int) (fg + (tg - fg) * ratio);
            int b = (int) (fb + (tb - fb) * ratio);
            result = result.append(Component.text(String.valueOf(text.charAt(i)), TextColor.color(r, g, b)));
        }
        return result;
    }

    private Component colored(String text, int hex) {
        return Component.text(text, TextColor.color(hex));
    }

    private DialogInput input(String key, String label) {
        return DialogInput.text(key, colored(label, 0xE1C4A2)).maxLength(64).build();
    }

    private ActionButton button(String label, Key key, int hex) {
        return ActionButton.builder(colored(label, hex))
                .action(DialogAction.customClick(key, null))
                .build();
    }

    private byte[] hash(String pass, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(pass.toCharArray(), salt, 210000, 256);
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    }

    private void kick(PlayerConfigurationConnection c, String reason) {
        c.disconnect(colored(reason, 0xFF5555));
    }

    private void logActivity(String line) {
        File logFile = new File(getDataFolder(), "activity.log");
        try {
            if (!logFile.exists()) logFile.createNewFile();
            try (FileWriter writer = new FileWriter(logFile, true)) {
                writer.write("[" + logFormat.format(new Date()) + "] " + line + System.lineSeparator());
            }
        } catch (IOException e) {
            getLogger().warning("Could not write to activity.log: " + e.getMessage());
        }
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        PlayerCommonConnection connection = event.getCommonConnection();
        if (!(connection instanceof PlayerConfigurationConnection)) return;
        PlayerConfigurationConnection c = (PlayerConfigurationConnection) connection;
        CompletableFuture<DialogResponseView> future = waiting.get(c.getProfile().getId());
        if (future == null) return;

        if (event.getIdentifier().equals(OK)) {
            future.complete(event.getDialogResponseView());
        } else if (event.getIdentifier().equals(CANCEL)) {
            future.complete(null);
        }
    }

    @EventHandler
    public void onClose(PlayerConnectionCloseEvent event) {
        CompletableFuture<DialogResponseView> future = waiting.get(event.getPlayerUniqueId());
        if (future != null) future.complete(null);
    }
}
