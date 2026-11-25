package mindustry.mod.balance;

import arc.files.*;
import arc.func.*;
import arc.struct.*;
import arc.util.*;
import arc.util.Http.*;
import arc.util.serialization.*;

import java.util.concurrent.atomic.*;

import static mindustry.Vars.*;

public class BalancePatchLoader{
    //TODO real values
    public static String repo = "MindustryBalancing/Balance-Patches", branch = "main", folder = "";

    private static final Fi cacheDir = dataDirectory.child("balance-cache");

    /** @param done always called on the main thread, possibly with a partial list; failed only if the listing itself failed */
    public static void load(Cons<Seq<BalancePatch>> done, Cons<Throwable> failed){
        Http.get(ghApi + "/repos/" + repo + "/git/trees/" + branch + "?recursive=1", res -> {
            Jval json = Jval.read(res.getResultAsString());
            if(json.getBool("truncated", false)) Log.warn("Balance repo tree was truncated; some patches won't be listed.");

            Seq<String[]> files = new Seq<>(); //{path, sha}
            for(Jval e : json.get("tree").asArray()){
                String path = e.getString("path", "");
                if(e.getString("type", "").equals("blob") && path.endsWith(".json") && path.startsWith(folder)){
                    files.add(new String[]{path, e.getString("sha", "")});
                }
            }

            Seq<BalancePatch> results = new Seq<>();
            if(files.isEmpty()){
                Core.app.post(() -> done.get(results));
                return;
            }

            AtomicInteger remaining = new AtomicInteger(files.size);
            Runnable finish = () -> {
                if(remaining.decrementAndGet() == 0) Core.app.post(() -> done.get(results));
            };

            cacheDir.mkdirs();
            for(String[] f : files){
                fetch(f[0], f[1], p -> {
                    if(p != null) synchronized(results){ results.add(p); }
                    finish.run();
                });
            }
        }, err -> Core.app.post(() -> failed.get(err)));
    }

    private static void fetch(String path, String sha, Cons<BalancePatch> out){
        Fi cached = cacheDir.child(sha + ".json");

        if(cached.exists()){
            out.get(parse(path, sha, cached, cached.readString()));
            return;
        }

        Http.get("https://raw.githubusercontent.com/" + repo + "/" + branch + "/" + path.replace(" ", "%20"), res -> {
            String text = res.getResultAsString();
            cached.writeString(text);
            out.get(parse(path, sha, cached, text));
        }, err -> {
            //rate limited / network failure: skip this one, keep going with the rest
            if(isRateLimit(err)) Log.warn("Rate limited while downloading balance patches.");
            else Log.err("Failed to download balance patch @", path, err);
            out.get(null);
        });
    }

    private static @Nullable BalancePatch parse(String path, String sha, Fi file, String text){
        try{
            Jval json = Jval.read(text);
            BalancePatch p = new BalancePatch();
            p.id = path;
            p.hash = sha;
            p.file = file;
            p.name = json.getString("name", Strings.getFileNameWithoutExtension(path));
            p.description = json.getString("description", null);
            p.author = json.getString("author", null);
            p.priority = json.getFloat("priority", 0f);
            //folder-based default: top-level folder name, e.g. "Silicon/edit.json" -> "Silicon"
            int slash = path.indexOf('/');
            String folderCategory = slash == -1 ? "" : path.substring(0, slash);
            //explicit field wins once you add it to data patches
            p.category = json.getString("category", folderCategory);
            p.sanitize();
            return p;
        }catch(Throwable t){
            Log.err("Invalid balance patch @", path, t);
            return null;
        }
    }

    private static boolean isRateLimit(Throwable t){
        return t instanceof HttpStatusException st && (st.status.code == 403 || st.status.code == 429);
    }
}