package mindustry.mod.balance;

import arc.files.*;
import arc.util.*;

public class BalancePatch{
    public String id;                 // stable key, e.g. repo path; used for selection + server sync
    public String name, description, author;
    public float priority = 0f;       // missing -> 0
    public @Nullable Fi file;         // downloaded patch data
    public @Nullable String hash; // git blob sha, send this to servers to verify both sides have identical data
    public String category = ""; // "" = uncategorized

    /** If true, name ties go a-z (later = wins). Flip this once the order is decided. */
    public static boolean tieAscending = true;

    /** Application order: lowest priority first, then name, then id. Last applied wins. */
    public static final java.util.Comparator<BalancePatch> applyOrder = (a, b) -> {
        int c = Float.compare(a.priority, b.priority);
        if(c != 0) return c;
        c = a.name.compareToIgnoreCase(b.name);
        if(c != 0) return tieAscending ? c : -c;
        return a.id.compareTo(b.id); // always deterministic
    };

    /** Call after parsing; NaN would sort last and surprise everyone. */
    public void sanitize(){
        if(Float.isNaN(priority) || Float.isInfinite(priority)) priority = 0f;
        if(name == null) name = id;
    }

    public boolean matches(String query){
        return name.toLowerCase().contains(query)
        || (author != null && author.toLowerCase().contains(query))
        || (description != null && description.toLowerCase().contains(query));
    }
}