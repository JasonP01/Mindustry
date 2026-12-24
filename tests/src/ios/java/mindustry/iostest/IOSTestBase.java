package mindustry.iostest;

import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Base class for tests that run scripts under iOS restrictions. */
public abstract class IOSTestBase{

    @BeforeAll
    static void bootIos(){
        IOSHarness.boot();
    }

    @BeforeEach
    void resetIos(){
        IOSHarness.reset();
    }

    /** Evaluates a script that returns a number, and fails if Rhino had to generate anything for it. */
    protected static int count(String js){
        int result = ((Number)IOSHarness.eval(js)).intValue();
        assertEquals(0, IOSHarness.bytecodeAttempts(), "bytecode generation attempted");
        assertEquals(0, IOSHarness.proxies(), "interface proxy generated");
        return result;
    }
}
