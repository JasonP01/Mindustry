package mindustry.mod.balance;

import arc.*;
import arc.graphics.*;
import arc.scene.event.*;
import arc.scene.style.*;
import arc.scene.ui.*;
import arc.scene.ui.layout.*;
import arc.struct.*;
import arc.util.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.mod.data.*;
import mindustry.ui.*;
import mindustry.ui.dialogs.*;

import static mindustry.Vars.*;

public class BalanceDialog extends BaseDialog{
    private static final Table categories = new Table();
    private final String settingsKey = "balancepatches-enabled";
    private final String feedbackURL = "https://github.com/MindustryBalancing/Balance-Patches"; //TODO

    private final Seq<BalancePatch> patches = new Seq<>();
    private final ObjectSet<String> enabled = new ObjectSet<>();

    /** Set this to whatever triggers the repo download; should end by calling setPatches(). */
    public @Nullable Runnable refresher;

    private TextField searchField;
    private @Nullable String searchString, categoryFilter;
    private Table list;

    public BalanceDialog(){
        super("@balance"); //title is not displayed

        for(String id : Core.settings.getString(settingsKey, "").split(",")){
            if(!id.isEmpty()) enabled.add(id);
        }

        shown(() -> {
            searchString = null;
            searchField.setText("");
            rebuild();
        });

        makeButtonOverlay();
        titleTable.remove();

        addCloseButton();
        buttons.button("@balance.disableall", Icon.cancel, () -> {
            enabled.clear();
            save();
            rebuild();
        }).size(210f, 64f);
        buttons.button("@balance.refresh", Icon.refresh, () -> {
            if(refresher != null) refresher.run();
        }).size(210f, 64f);

        Table top = new Table();
        top.defaults().size(50f).pad(4f);
        top.table(Styles.grayPanel, t -> {
            t.margin(8f);
            t.add("@balance").color(Pal.accent);
        }).height(50f);
        top.add().growX();
        top.button("@balance.feedback", Icon.link, Styles.grayt, () -> Core.app.openURI(feedbackURL))
        .marginLeft(10f).size(200f, 50f).pad(4f);

        cont.top().left();
        cont.add(top).growX().left().row();

        cont.add("@balance.warning").color(Pal.accent).wrap().growX().pad(6f).row();

        cont.table(search -> {
            search.image(Icon.zoom);
            searchField = search.field("", t -> {
                searchString = t.length() > 0 ? t.toLowerCase() : null;
                rebuild();
            }).growX().get();
            searchField.setMessageText("@search");
        }).growX().row();

        cont.pane(t -> list = t).grow().top();
    }

    /** Call when the downloaded patch list changes. */
    public void setPatches(Seq<BalancePatch> newPatches){
        newPatches.each(BalancePatch::sanitize);
        patches.set(newPatches);
        //forget selections for patches that no longer exist
        // enabled.removeAll((id -> !patches.contains(p -> p.id.equals(id))));
        save();
        if(isShown()) rebuild();
    }

    private void rebuildCategories(){
        categories.clearChildren();
        categories.left().defaults().height(40f).pad(2f);

        categories.button("@balance.category.all", (Drawable)Styles.grayTogglei, () -> { categoryFilter = null; rebuild(); })
        .checked(b -> categoryFilter == null).minWidth(80f);

        ObjectSet<String> seen = new ObjectSet<>();
        for(BalancePatch p : patches){
            if(p.category.isEmpty() || !seen.add(p.category)) continue;
            String c = p.category;
            categories.button(c, (Drawable)Styles.grayTogglei, () -> { categoryFilter = c; rebuild(); })
            .checked(b -> c.equals(categoryFilter)).minWidth(80f);
        }
    }

    /** What actually gets applied, in the correct order (last one wins). */
    public Seq<BalancePatch> getActivePatches(){
        return patches.select(p -> enabled.contains(p.id)).sort(BalancePatch.applyOrder);
    }

    public boolean hasActivePatches(){
        return enabled.size > 0;
    }

    private void downloadPatches() {
        ui.loadfrag.show("@balance.downloading");
        BalancePatchLoader.load(list -> {
            ui.loadfrag.hide();
            setPatches(list);
        }, err -> {
            ui.loadfrag.hide();
            ui.showException(err);
        });
    }

    private void toggle(BalancePatch p){
        if(!enabled.add(p.id)) enabled.remove(p.id);
        save();
        rebuild();
    }

    private void save(){
        Core.settings.put(settingsKey, enabled.toSeq().toString(","));
    }

    private void rebuild(){
        list.center().top();
        list.clearChildren();
        list.marginBottom(70f);

        Seq<BalancePatch> active = getActivePatches();
        Seq<BalancePatch> sorted = patches.copy().sort(BalancePatch.applyOrder);
        boolean any = false;

        for(BalancePatch p : sorted){
            if(searchString != null && !p.matches(searchString)) continue;
            if(categoryFilter != null && !categoryFilter.equals(p.category)) continue;
            any = true;

            boolean on = enabled.contains(p.id);
            int order = active.indexOf(p);

            list.table(Styles.grayPanel, row -> {
                row.touchable = Touchable.enabled;
                row.left().margin(8f);

                row.image(Tex.whiteui, on ? Pal.accent : Pal.gray).growY().width(4f).padRight(10f);
                row.image(Icon.ok).size(32f).color(on ? Color.lime : Color.darkGray).padRight(10f);

                row.table(info -> {
                    info.left().defaults().left();
                    info.add(p.author == null ? p.name : p.name + " [gray]by " + p.author).row();
                    if(p.description != null && !p.description.isEmpty()){
                        info.add(p.description).color(Color.lightGray).wrap().growX().row();
                    }
                }).growX();

                row.table(side -> {
                    side.right().defaults().right();
                    side.add("[lightgray]priority " + p.priority).row();
                    if(on) side.add("#" + (order + 1)).color(Pal.accent);
                }).padLeft(10f);

                row.clicked(() -> toggle(p));
            }).growX().minHeight(70f).pad(3f).row();
        }

        if(!any){
            list.add("@balance.none").pad(20f);
        }
    }
}