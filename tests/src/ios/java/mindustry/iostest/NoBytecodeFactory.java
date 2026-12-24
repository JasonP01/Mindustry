package mindustry.iostest;

import mindustry.*;
import rhino.*;

/** Refuses to generate classes when the game thinks that it is on iOS. Contexts are not switched to interpreter mode here, as that is up to the platform. */
public final class NoBytecodeFactory extends ContextFactory{
    /** Counted separately, as scripts can catch the error. */
    public volatile int attempts;

    @Override
    protected GeneratedClassLoader createClassLoader(ClassLoader parent){
        if(!Vars.ios) return super.createClassLoader(parent);
        attempts++;
        throw new AssertionError("Bytecode generation attempted on iOS");
    }
}
