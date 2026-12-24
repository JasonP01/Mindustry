package mindustry.iostest;

import arc.*;
import arc.backend.headless.*;
import arc.files.*;
import arc.util.*;
import mindustry.*;
import mindustry.core.*;
import mindustry.core.GameState.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.net.*;
import mindustry.type.*;
import rhino.*;

import java.lang.reflect.*;
import java.util.*;

import static mindustry.Vars.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Boots a headless game that runs scripts the way iOS does, and evaluates scripts in the real script scope.
 * The application thread stops after loading, so everything runs on the test thread, which is also where scripts are loaded.
 */
public final class IOSHarness{
    private static final NoBytecodeFactory factory = new NoBytecodeFactory();
    private static boolean booted;

    private IOSHarness(){}

    /** Loads the game. Does nothing if already loaded. */
    public static synchronized void boot(){
        if(booted) return;
        booted = true;

        ContextFactory.initGlobal(factory);
        Log.useColors = false;

        Fi dataDir = new Fi(System.getProperty("iostest.data.dir", "../../tests/build/ios_test_data"));
        dataDir.deleteDirectory();

        boolean[] begins = {false};
        Throwable[] exceptionThrown = {null};

        ApplicationCore core = new ApplicationCore(){
            @Override
            public void setup(){
                Core.settings.setDataDirectory(dataDir);
                headless = true;
                net = new Net(null);
                tree = new FileTree();
                Vars.init();
                //must be set after init, which assigns it
                ios = true;
                platform = new Platform(){
                    //same as IOSLauncher
                    @Override
                    public Context getScriptContext(){
                        Context context = Context.getCurrentContext();
                        if(context == null) context = Context.enter();
                        context.setOptimizationLevel(-1);
                        return context;
                    }
                };
                content.createBaseContent();
                mods.loadScripts();
                content.createModContent();

                add(logic = new Logic());
                add(netServer = new NetServer());

                content.init();
            }

            @Override
            public void init(){
                super.init();
                begins[0] = true;
                Thread.currentThread().interrupt();
            }
        };

        new HeadlessApplication(core, throwable -> exceptionThrown[0] = throwable);

        while(!begins[0]){
            if(exceptionThrown[0] != null) fail(exceptionThrown[0]);
            Threads.sleep(10);
        }

        assertFalse(mods.getScripts().hasErrored(), "global.js failed to load");
    }

    /** Clears the world and everything that Rhino has generated so far. */
    public static void reset(){
        Time.setDeltaProvider(() -> 1f);
        logic.reset();
        state.set(State.menu);
        factory.attempts = 0;
        ClassCache.get(mods.getScripts().scope).clearCaches();
    }

    public static void spawn(UnitType type, Team team, int amount){
        for(int i = 0; i < amount; i++){
            Unit unit = type.create(team);
            unit.set(0f, 0f);
            unit.add();
        }
    }

    public static Object eval(String js){
        return mods.getScripts().context.evaluateString(mods.getScripts().scope, js, "iostest", 1);
    }

    /** @return how many times Rhino tried to define a class since the last reset. */
    public static int bytecodeAttempts(){
        return factory.attempts;
    }

    /** @return how many interfaces Rhino made a {@link Proxy} for since the last reset. These don't use a class loader, so the factory can't see them. */
    public static int proxies(){
        try{
            Field field = ClassCache.class.getDeclaredField("interfaceAdapterCache");
            field.setAccessible(true);
            Map<?, ?> cache = (Map<?, ?>)field.get(ClassCache.get(mods.getScripts().scope));
            return cache == null ? 0 : cache.size();
        }catch(ReflectiveOperationException e){
            throw new AssertionError("Rhino's interface adapter cache has changed", e);
        }
    }
}
