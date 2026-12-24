package mindustry.ios.scripts;

import rhino.*;

/** The each() function of arrays returned by {@link ScriptAdapter#toJs(Object)}. */
public final class EachFunction extends BaseFunction{
    private final Object[] elements;

    public EachFunction(Object[] elements){
        this.elements = elements;
    }

    @Override
    public Object call(Context cx, Scriptable scope, Scriptable thisObj, Object[] args){
        if(args.length == 0 || !(args[0] instanceof Function f)) throw Context.reportRuntimeError("each() expects a function");
        for(Object element : elements) ScriptAdapter.run(f, element);
        return Undefined.instance;
    }
}
