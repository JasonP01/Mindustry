package mindustry.ios.scripts;

import rhino.*;

import static mindustry.Vars.*;

/** Script API for iOS. Functions are passed as Rhino objects, so that Rhino never has to generate classes for them. */
public final class IOSJS{
    private IOSJS(){}

    /** @return a script array with a snapshot of all units. */
    public static Scriptable getAllUnits(){
        return ScriptAdapter.toJs(state.entities.unit.copy());
    }

    /** @return a script array with a snapshot of all units that match the filter. */
    public static Scriptable getAllUnits(Function filter){
        return ScriptAdapter.toJs(state.entities.unit.copy().retainAll(u -> ScriptAdapter.bool(filter, u)));
    }
}
