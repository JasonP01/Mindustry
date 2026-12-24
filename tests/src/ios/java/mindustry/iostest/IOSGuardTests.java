package mindustry.iostest;

import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/** Makes sure that unsafe scripts are noticed; the other tests mean nothing otherwise. */
public class IOSGuardTests extends IOSTestBase{

    @Test
    void interfaceProxyIsDetected(){
        IOSHarness.eval("Seq.with(1, 2).each(function(x){})");
        assertTrue(IOSHarness.proxies() > 0, "passing a function as Cons went unnoticed");
    }

    @Test
    void javaAdapterIsDetected(){
        assertThrows(Throwable.class, () -> IOSHarness.eval("new java.lang.Runnable({run: function(){}})"));
        assertTrue(IOSHarness.bytecodeAttempts() > 0, "the bytecode guard did not trip");
    }
}
