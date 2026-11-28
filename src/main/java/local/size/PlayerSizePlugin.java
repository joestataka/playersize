package local.size;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 玩家自身体型调节：/size 弹出原生对话框输入 0.1 ~ 10，或直接 /size <数值>。
 */
public final class PlayerSizePlugin extends JavaPlugin implements Listener, CommandExecutor {

    private static final double MIN = 0.1D;
    private static final double MAX = 10.0D;
    private static final String PERM = "playersize.use";

    private final Map<UUID, Double> sizes = new ConcurrentHashMap<>();
    private final Map<UUID, Long> waiting = new ConcurrentHashMap<>();
    private File dataFile;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        dataFile = new File(getDataFolder(), "data.yml");
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().warning("无法创建数据目录: " + getDataFolder());
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
        if (data.isConfigurationSection("sizes")) {
            for (String key : data.getConfigurationSection("sizes").getKeys(false)) {
                try {
                    sizes.put(UUID.fromString(key), data.getDouble("sizes." + key, 1.0D));
                } catch (IllegalArgumentException ignored) {
                    // 忽略损坏的 key
                }
            }
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("size") != null) {
            getCommand("size").setExecutor(this);
        }
        getLogger().info("PlayerSize 已启用，已记录 " + sizes.size() + " 名玩家体型");
    }

    @Override
    public void onDisable() {
        save();
    }

    // ---------------------------------------------------------------- 命令

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("verify")) {
            // 自检：在服务器主线程构建一个对话框，确认 Dialog API 可用
            Bukkit.getScheduler().runTask(this, () -> {
                try {
                    buildDialog(1.0D);
                    sender.sendMessage(Component.text("对话框构建成功，Dialog API 可用。", NamedTextColor.GREEN));
                } catch (Throwable t) {
                    sender.sendMessage(Component.text("对话框构建失败: " + t, NamedTextColor.RED));
                    t.printStackTrace();
                }
            });
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("这个命令只能由玩家执行。", NamedTextColor.RED));
            return true;
        }
        if (!player.hasPermission(PERM)) {
            player.sendMessage(Component.text("你没有权限调节体型。", NamedTextColor.RED));
            return true;
        }
        if (args.length == 0) {
            openDialog(player);
            return true;
        }
        String arg = args[0].trim().toLowerCase();
        if (arg.equals("reset")) {
            setSize(player, 1.0D);
            return true;
        }
        Double value = parse(arg);
        if (value == null) {
            player.sendMessage(Component.text("数字格式不对，请输入 " + fmt(MIN) + " ~ " + fmt(MAX) + " 之间的数字，例如 1.5。", NamedTextColor.RED));
            return true;
        }
        setSize(player, value);
        return true;
    }

    // ---------------------------------------------------------------- 对话框

    private void openDialog(Player player) {
        double current = currentSize(player);
        try {
            Dialog dialog = buildDialog(current);
            player.showDialog(dialog);
        } catch (Throwable t) {
            // 客户端/服务端不支持对话框时退回聊天输入
            getLogger().warning("打开体型对话框失败，改用聊天输入: " + t);
            waiting.put(player.getUniqueId(), System.currentTimeMillis());
            player.sendMessage(Component.text("请在聊天栏输入 " + fmt(MIN) + " ~ " + fmt(MAX) + " 的数字（输入 cancel 取消，30 秒内有效）。", NamedTextColor.YELLOW));
        }
    }

    /** 构建输入体型的原生对话框（不依赖具体玩家）。 */
    private Dialog buildDialog(double current) {
        {
            DialogBase base = DialogBase.builder(Component.text("调节体型大小"))
                    .body(List.of(
                            DialogBody.plainMessage(Component.text("请输入 " + fmt(MIN) + " ~ " + fmt(MAX) + " 之间的数字，例如 1.5。")),
                            DialogBody.plainMessage(Component.text("1 = 原体型；小于 1 变小，大于 1 变大。")),
                            DialogBody.plainMessage(Component.text("当前体型：" + fmt(current)), 200)
                    ))
                    .inputs(List.of(
                            DialogInput.text("size", Component.text("体型大小 (" + fmt(MIN) + "-" + fmt(MAX) + ")"))
                                    .initial(fmt(current))
                                    .maxLength(6)
                                    .build()
                    ))
                    .canCloseWithEscape(true)
                    .build();

            ActionButton yes = ActionButton.builder(Component.text("确定"))
                    .action(DialogAction.customClick(
                            (DialogResponseView view, Audience audience) -> {
                                if (!(audience instanceof Player p)) {
                                    return;
                                }
                                String raw = view.getText("size");
                                Double v = parse(raw);
                                if (v == null) {
                                    p.sendMessage(Component.text("输入无效，请输入 " + fmt(MIN) + " ~ " + fmt(MAX) + " 之间的数字。", NamedTextColor.RED));
                                    return;
                                }
                                runMain(() -> setSize(p, v));
                            },
                            ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build()))
                    .build();
            ActionButton no = ActionButton.builder(Component.text("取消")).build();

            return Dialog.create(factory -> factory.empty()
                    .base(base)
                    .type(DialogType.confirmation(yes, no)));
        }
    }

    // ---------------------------------------------------------------- 聊天兜底

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Long since = waiting.remove(id);
        if (since == null) {
            return;
        }
        if (System.currentTimeMillis() - since > 30_000L) {
            return;
        }
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        Player player = event.getPlayer();
        if (text.equalsIgnoreCase("cancel") || text.equals("取消")) {
            player.sendMessage(Component.text("已取消体型调整。", NamedTextColor.GRAY));
            return;
        }
        if (parse(text) == null) {
            player.sendMessage(Component.text("输入无效，请输入 " + fmt(MIN) + " ~ " + fmt(MAX) + " 之间的数字。", NamedTextColor.RED));
            return;
        }
        Double v = parse(text);
        runMain(() -> setSize(player, v));
    }

    // ---------------------------------------------------------------- 应用 / 持久化

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Double saved = sizes.get(player.getUniqueId());
        if (saved != null) {
            runMain(() -> apply(player, saved));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        waiting.remove(event.getPlayer().getUniqueId());
    }

    private void setSize(Player player, double value) {
        apply(player, value);
        player.sendMessage(Component.text("体型已调整为 " + fmt(value) + "。", NamedTextColor.GREEN));
        if (value > 1.05D) {
            player.sendMessage(Component.text("提示：变大后注意别卡在狭窄的地方，卡住了可以用 /size reset 恢复。", NamedTextColor.GRAY));
        }
    }

    private void apply(Player player, double value) {
        AttributeInstance attr = player.getAttribute(Attribute.SCALE);
        if (attr == null) {
            player.sendMessage(Component.text("当前服务器不支持体型属性。", NamedTextColor.RED));
            return;
        }
        attr.setBaseValue(clamp(value));
        sizes.put(player.getUniqueId(), clamp(value));
        data.set("sizes." + player.getUniqueId(), clamp(value));
        save();
    }

    private double currentSize(Player player) {
        return sizes.getOrDefault(player.getUniqueId(), 1.0D);
    }

    private void save() {
        if (data == null || dataFile == null) {
            return;
        }
        try {
            data.save(dataFile);
        } catch (IOException e) {
            getLogger().warning("保存体型数据失败: " + e.getMessage());
        }
    }

    private void runMain(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(this, task);
        }
    }

    // ---------------------------------------------------------------- 工具

    private static Double parse(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().replace(',', '.').replace('，', '.');
        if (s.isEmpty()) {
            return null;
        }
        try {
            double v = Double.parseDouble(s);
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                return null;
            }
            if (v < MIN - 1.0E-9 || v > MAX + 1.0E-9) {
                return null;
            }
            return clamp(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double clamp(double v) {
        return Math.max(MIN, Math.min(MAX, v));
    }

    private static String fmt(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.2f", v);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.equals("1") ? "1" : s;
    }
}