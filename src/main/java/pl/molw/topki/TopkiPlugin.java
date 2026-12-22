package pl.molw.topki;

import de.oliver.fancyholograms.api.FancyHologramsPlugin;
import de.oliver.fancyholograms.api.data.TextHologramData;
import de.oliver.fancyholograms.api.hologram.Hologram;
import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class TopkiPlugin extends JavaPlugin implements Listener {
    private static final List<String> TYPY = List.of("kasa", "kille", "zgony", "czas", "ranking", "klany");
    private File plik;
    private YamlConfiguration dane;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        plik = new File(getDataFolder(), "data.yml");
        dane = YamlConfiguration.loadConfiguration(plik);
        getServer().getPluginManager().registerEvents(this, this);
        long ticki = Math.max(5, getConfig().getInt("odswiezanie-sekundy", 60)) * 20L;
        Bukkit.getScheduler().runTaskTimer(this, this::odswiez, 100L, ticki);
    }

    @Override
    public void onDisable() {
        if (dane == null) return;
        Bukkit.getOnlinePlayers().forEach(this::zbierz);
        zapisz();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        zbierz(e.getPlayer());
        zapisz();
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String akcja = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "";
        String typ = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        Set<String> aktywne = new LinkedHashSet<>(dane.getStringList("aktywne"));

        if (akcja.equals("odswiez")) {
            reloadConfig();
            odswiez();
            s.sendMessage("§aTopki odświeżone!");
        } else if ((akcja.equals("stworz") || akcja.equals("usun")) && TYPY.contains(typ)) {
            if (akcja.equals("stworz")) aktywne.add(typ);
            else aktywne.remove(typ);
            dane.set("aktywne", new ArrayList<>(aktywne));
            odswiez();
            if (akcja.equals("usun")) {
                s.sendMessage("§aTopka " + typ + " nie będzie już odświeżana.");
                return true;
            }
            List<String> brak = new ArrayList<>();
            for (int i = 1; i <= 4; i++) {
                if (hologram(typ + i) == null) brak.add(typ + i);
            }
            s.sendMessage(brak.isEmpty() ? "§aTopka " + typ + " działa!"
                    : "§eBrakuje hologramów tekstowych: " + String.join(", ", brak)
                    + ". Stwórz je, uzupełnią się same.");
        } else {
            s.sendMessage("§e/topka stworz|usun <" + String.join("|", TYPY) + ">, /topka odswiez");
        }
        return true;
    }

    private void odswiez() {
        Bukkit.getOnlinePlayers().forEach(this::zbierz);
        dane.getStringList("aktywne").forEach(this::rysuj);
        zapisz();
    }

    private void zbierz(Player p) {
        String baza = "gracze." + p.getUniqueId() + ".";
        dane.set(baza + "nick", p.getName());
        dane.set(baza + "kille", p.getStatistic(Statistic.PLAYER_KILLS));
        dane.set(baza + "zgony", p.getStatistic(Statistic.DEATHS));
        dane.set(baza + "czas", p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20);
        for (String typ : List.of("kasa", "ranking")) {
            Double v = liczba(papi(p, typ));
            if (v != null) dane.set(baza + typ, v);
        }
        String tag = papi(p, "klantag").replace(":", "").replace("*", "").replace(".", "").trim();
        Double r = liczba(papi(p, "klanranking"));
        if (r != null && !tag.isEmpty() && !tag.equals("-") && !tag.equalsIgnoreCase("brak")) {
            dane.set("klany." + tag, r);
        }
    }

    private String papi(Player p, String klucz) {
        String wzor = getConfig().getString("placeholdery." + klucz, "");
        String wynik = PlaceholderAPI.setPlaceholders(p, wzor);
        if (wynik.equals(wzor)) return "";
        return ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', wynik)).trim();
    }

    private static Double liczba(String tekst) {
        String t = tekst.toLowerCase(Locale.ROOT).replace(" ", "").replace("$", "");
        double razy = 1;
        for (String[] s : new String[][]{{"mld", "1e9"}, {"mln", "1e6"}, {"k", "1e3"}, {"m", "1e6"}, {"b", "1e9"}}) {
            if (t.endsWith(s[0])) {
                razy = Double.parseDouble(s[1]);
                t = t.substring(0, t.length() - s[0].length());
                break;
            }
        }
        int przecinek = t.lastIndexOf(',');
        int kropka = t.lastIndexOf('.');
        if (przecinek >= 0 && kropka >= 0) {
            t = przecinek > kropka ? t.replace(".", "").replace(',', '.') : t.replace(",", "");
        } else if (przecinek >= 0) {
            boolean ulamek = razy > 1 || t.length() - przecinek - 1 < 3;
            if (ulamek) t = t.substring(0, przecinek).replace(",", "") + "." + t.substring(przecinek + 1);
            else t = t.replace(",", "");
        }
        try {
            return Double.parseDouble(t) * razy;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private record Wpis(String nazwa, double wartosc) {}

    private void rysuj(String typ) {
        boolean klany = typ.equals("klany");
        List<Wpis> top = new ArrayList<>();
        ConfigurationSection sekcja = dane.getConfigurationSection(klany ? "klany" : "gracze");
        if (sekcja != null) {
            for (String k : sekcja.getKeys(false)) {
                if (klany) top.add(new Wpis(k, sekcja.getDouble(k)));
                else if (sekcja.contains(k + "." + typ)) {
                    top.add(new Wpis(sekcja.getString(k + ".nick"), sekcja.getDouble(k + "." + typ)));
                }
            }
        }
        top.sort(Comparator.comparingDouble(Wpis::wartosc).reversed());
        String tytul = getConfig().getString("tytuly." + typ, typ);

        for (int i = 0; i < 3; i++) {
            Wpis w = i < top.size() ? top.get(i) : null;
            ustaw(typ + (i + 1), List.of(tytul, "&6&lTOP " + (i + 1),
                    "&f" + (w == null ? "brak" : w.nazwa()),
                    "&a" + (w == null ? "-" : format(typ, w.wartosc()))));
        }
        List<String> linie = new ArrayList<>();
        linie.add(tytul);
        for (int i = 3; i < 10; i++) {
            linie.add("&eTOP " + (i + 1) + " " + (i < top.size()
                    ? "&f" + top.get(i).nazwa() + " &8- &a" + format(typ, top.get(i).wartosc())
                    : "&7brak"));
        }
        ustaw(typ + "4", linie);
    }

    private static String format(String typ, double x) {
        if (typ.equals("czas")) {
            long s = (long) x;
            return (s / 3600) + "h " + (s % 3600 / 60) + "m";
        }
        if (typ.equals("kasa")) {
            if (x >= 1e9) return krotko(x / 1e9) + "mld$";
            if (x >= 1e6) return krotko(x / 1e6) + "mln$";
            if (x >= 1e3) return krotko(x / 1e3) + "k$";
            return krotko(x) + "$";
        }
        return krotko(x);
    }

    private static String krotko(double x) {
        return x == Math.rint(x) ? String.valueOf((long) x) : String.format(Locale.US, "%.2f", x);
    }

    private Hologram hologram(String nazwa) {
        return FancyHologramsPlugin.get().getHologramManager().getHologram(nazwa).orElse(null);
    }

    private void ustaw(String nazwa, List<String> linie) {
        Hologram h = hologram(nazwa);
        if (h != null && h.getData() instanceof TextHologramData tekst && !linie.equals(tekst.getText())) {
            tekst.setText(new ArrayList<>(linie));
        }
    }

    private void zapisz() {
        try {
            dane.save(plik);
        } catch (IOException e) {
            getLogger().warning("Nie można zapisać data.yml: " + e.getMessage());
        }
    }
}
