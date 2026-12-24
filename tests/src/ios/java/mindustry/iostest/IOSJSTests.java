package mindustry.iostest;

import mindustry.content.*;
import mindustry.game.*;
import mindustry.ios.scripts.*;
import org.junit.jupiter.api.*;
import rhino.*;

import static org.junit.jupiter.api.Assertions.*;

public class IOSJSTests extends IOSTestBase{

    @BeforeEach
    void spawnUnits(){
        IOSHarness.spawn(UnitTypes.dagger, Team.sharded, 5);
        IOSHarness.spawn(UnitTypes.flare, Team.crux, 3);
    }

    @Test
    void getAllUnitsReturnsEveryUnit(){
        assertEquals(8, count("IOSJS.getAllUnits().length"));
    }

    @Test
    void getAllUnitsFiltersByType(){
        assertEquals(3, count("IOSJS.getAllUnits(e => e.type == UnitTypes.flare).length"));
    }

    @Test
    void getAllUnitsFiltersWithFunction(){
        assertEquals(5, count("IOSJS.getAllUnits(function(e){ return e.team == Team.sharded }).length"));
    }

    @Test
    void eachVisitsEveryUnit(){
        assertEquals(8, count("var n = 0; IOSJS.getAllUnits().each(function(u){ n++ }); n"));
    }

    @Test
    void eachRejectsNonFunctions(){
        assertThrows(RhinoException.class, () -> IOSHarness.eval("IOSJS.getAllUnits().each(1)"));
    }

    @Test
    void resultIsIterable(){
        assertEquals(8, count("var n = 0; for(var u of IOSJS.getAllUnits()) n++; n"));
    }

    @Test
    void resultIsSnapshot(){
        assertEquals(8, count("var n = 0; IOSJS.getAllUnits().each(u => { u.remove(); n++ }); n"));
        assertEquals(0, count("IOSJS.getAllUnits().length"));
    }

    @Test
    void eachIsHiddenFromEnumeration(){
        assertEquals(8, count("var n = 0; for(var key in IOSJS.getAllUnits()) n++; n"));
    }

    @Test
    void toJsConvertsCollections(){
        assertEquals(3, count("ScriptAdapter.toJs(IntSeq.with(1, 2, 3)).length"));
        assertEquals(6, count("ScriptAdapter.toJs(IntSeq.with(1, 2, 3)).reduce((a, b) => a + b)"));
        assertEquals(2, count("ScriptAdapter.toJs(FloatSeq.with(1, 2)).length"));
        assertEquals(2, count("var s = new Seq(); s.add('a'); s.add('b'); ScriptAdapter.toJs(s).length"));
        assertEquals(2, count("var q = new Queue(); q.add('a'); q.add('b'); ScriptAdapter.toJs(q).length"));
        assertEquals(1, count("var l = new java.util.ArrayList(); l.add('a'); ScriptAdapter.toJs(l).length"));
    }

    @Test
    void toJsRejectsUnsupportedTypes(){
        assertThrows(RhinoException.class, () -> IOSHarness.eval("ScriptAdapter.toJs(new java.util.HashMap())"));
    }

    @Test
    void functionsRunOutsideOfScriptThreads() throws Exception{
        Function function = (Function)IOSHarness.eval("(function(a, b){ return a + b == 3 && Packages.rhino.Context.getCurrentContext().getOptimizationLevel() == -1 })");
        boolean[] result = {false, false};

        Thread thread = new Thread(() -> {
            result[0] = ScriptAdapter.bool(function, 1, 2);
            result[1] = Context.getCurrentContext() == null;
        });
        thread.start();
        thread.join();

        assertEquals(0, IOSHarness.bytecodeAttempts(), "bytecode generation attempted");
        assertTrue(result[0], "wrong result, or not in interpreter mode");
        assertTrue(result[1], "context was not exited");
    }
}
