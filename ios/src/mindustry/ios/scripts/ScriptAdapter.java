package mindustry.ios.scripts;

import arc.func.*;
import arc.struct.*;
import arc.struct.Queue;
import mindustry.*;
import rhino.*;

import java.util.*;

/** The only place that touches Rhino invocation. */
public final class ScriptAdapter{
    private ScriptAdapter(){}

    private static Object invoke(Function f, Object a, Object b, int n){
        Context cx = Context.getCurrentContext();
        boolean entered = false;
        if(cx == null){
            //not on a script thread; the platform context is needed here, as the default one is not in interpreter mode
            cx = Vars.platform.getScriptContext();
            entered = true;
        }
        try{
            Scriptable scope = f.getParentScope();
            //raw Java objects must be wrapped before JS sees them as args
            Object[] args = switch(n){
                case 0 -> ScriptRuntime.emptyArgs;
                case 1 -> new Object[]{Context.javaToJS(a, scope)};
                default -> new Object[]{Context.javaToJS(a, scope), Context.javaToJS(b, scope)};
            };
            return f.call(cx, scope, scope, args);
        }finally{
            if(entered) Context.exit();
        }
    }

    //void
    public static void run(Function f){ invoke(f, null, null, 0); }
    public static void run(Function f, Object a){ invoke(f, a, null, 1); }
    public static void run(Function f, Object a, Object b){ invoke(f, a, b, 2); }

    //boolean (Boolf, Boolf2)
    public static boolean bool(Function f, Object a){ return toBool(invoke(f, a, null, 1)); }
    public static boolean bool(Function f, Object a, Object b){ return toBool(invoke(f, a, b, 2)); }

    //numeric (Floatf, Intf, ...)
    public static float num(Function f, Object a){ return (float)Context.toNumber(invoke(f, a, null, 1)); }
    public static int integer(Function f, Object a){ return (int)Context.toNumber(invoke(f, a, null, 1)); }

    //object (Prov, Func)
    public static Object obj(Function f){ return unwrap(invoke(f, null, null, 0)); }
    public static Object obj(Function f, Object a){ return unwrap(invoke(f, a, null, 1)); }

    private static boolean toBool(Object r){
        return r instanceof Boolean b ? b : Context.toBoolean(r);
    }

    private static Object unwrap(Object r){
        return r instanceof Wrapper w ? w.unwrap() : r;
    }

    /** Converts an array or list into a script array, with an additional each() function. */
    public static Scriptable toJs(Object source){
        Object[] elements = elements(source);
        Context cx = Context.getCurrentContext();
        Scriptable scope = ScriptRuntime.getTopCallScope(cx);

        Object[] wrapped = new Object[elements.length];
        for(int i = 0; i < wrapped.length; i++) wrapped[i] = Context.javaToJS(elements[i], scope);

        Scriptable array = cx.newArray(scope, wrapped);
        EachFunction each = new EachFunction(elements);
        each.setParentScope(scope);
        ((ScriptableObject)array).defineProperty("each", each, ScriptableObject.DONTENUM);
        return array;
    }

    private static Object[] elements(Object source){
        if(source instanceof Object[] array) return array;
        if(source instanceof Seq<?> seq) return seq.toArray(Object.class);
        if(source instanceof Queue<?> queue) return fill(queue.size, queue::get);
        if(source instanceof IntSeq ints) return fill(ints.size, ints::get);
        if(source instanceof FloatSeq floats) return fill(floats.size, floats::get);
        if(source instanceof Collection<?> collection) return collection.toArray();
        throw Context.reportRuntimeError("Array type " + source.getClass().getName() + " is not supported");
    }

    private static Object[] fill(int size, Func<Integer, Object> getter){
        Object[] out = new Object[size];
        for(int i = 0; i < size; i++) out[i] = getter.get(i);
        return out;
    }
}
