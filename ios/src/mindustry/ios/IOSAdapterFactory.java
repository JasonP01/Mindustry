package mindustry.ios;

import arc.struct.*;
import org.robovm.rt.*;
import org.robovm.rt.bro.*;
import org.robovm.rt.bro.annotation.*;
import rhino.*;

import java.lang.reflect.*;

/**
 * Creates the classes of extend() and JavaAdapter. RoboVM can't load bytecode, but it can create {@link Proxy} classes while running.
 * This makes it create one with a different superclass, which only overrides the methods that the script does.
 */
@Library(Library.INTERNAL)
public class IOSAdapterFactory implements AdapterFactory{
    //offsets in the structs of RoboVM 2.3.26, see types.h; these must be checked when RoboVM is updated
    private static final int
    classGc = 24, classTypeInfo = 32, classTable = 40, classInterfaceTables = 48, classSuper = 72, classInterfaces = 112, classMethods = 128,
    classDataOffset = 148, classDataSize = 152, classSize = 160,
    methodName = 16, methodDesc = 24, methodIndex = 32, methodAccess = 36, methodCodeSize = 40, methodImpl = 56, methodSyncImpl = 64, methodSize = 80,
    typeClasses = 12, typeInterfaces = 16, typeSize = 20,
    threadEnv = 8, envThrowable = 16;

    private final ObjectMap<Class<?>, MethodTypes[]> overrides = new ObjectMap<>();
    private final ObjectMap<Member, Long> direct = new ObjectMap<>();
    private final Field methodPointer, constructorPointer, threadPointer;
    private final Method invoke;
    private final long handler;

    static{
        Bro.bind();
    }

    public IOSAdapterFactory(){
        try{
            (methodPointer = Method.class.getDeclaredField("method")).setAccessible(true);
            (constructorPointer = Constructor.class.getDeclaredField("method")).setAccessible(true);
            (threadPointer = Thread.class.getDeclaredField("threadPtr")).setAccessible(true);
            (invoke = Method.class.getDeclaredMethod("internalInvoke", long.class, Class[].class, Object.class, Object[].class)).setAccessible(true);
            handler = VM.getCallbackMethodImpl(IOSAdapterFactory.class.getDeclaredMethod("handle", long.class, long.class, long.class, long.class, long.class));
        }catch(Exception e){
            throw new RuntimeException(e);
        }
    }

    @Bridge
    private static native @Pointer long rvmProxyCreateProxyClass(@Pointer long env, @Pointer long superClass, @Pointer long loader, @Pointer long name,
    int interfaceCount, @Pointer long interfaces, int dataSize, int dataOffset, short references, @Pointer long handler);

    @Bridge
    private static native void rvmThrow(@Pointer long env, @Pointer long throwable);

    @Override
    public synchronized Class<?> createClass(String name, Class<?> superClass, Class<?>[] interfaces, Method[] methods){
        ObjectIntMap<String> indices = new ObjectIntMap<>();
        MethodTypes[] types = new MethodTypes[methods.length];
        for(int i = 0; i < methods.length; i++){
            types[i] = new MethodTypes(methods[i]);
            indices.put(signature(pointer(methods[i])), i);
        }

        Seq<Class<?>> allInterfaces = new Seq<>();
        for(Class<?> c = superClass; c != null; c = c.getSuperclass()){
            for(Class<?> i : c.getInterfaces()) addInterface(i, allInterfaces);
        }
        for(Class<?> i : interfaces) addInterface(i, allInterfaces);

        long parent = VM.getObjectAddress(superClass), copy = copyClass(superClass, indices);
        for(Class<?> i : allInterfaces) copyMethods(i, copy, indices);
        VM.setPointer(copy + classTypeInfo, createTypeInfo(parent, interfaces));

        //instances have one more field, for their Instance
        int dataOffset = (VM.getInt(parent + classDataSize) + 7) & ~7;
        long env;
        try{
            env = VM.getPointer(threadPointer.getLong(Thread.currentThread()) + threadEnv);
        }catch(IllegalAccessException e){
            throw new RuntimeException(e);
        }

        long type = rvmProxyCreateProxyClass(env, copy, VM.getObjectAddress(superClass.getClassLoader()), VM.getStringUTFChars(name.replace('.', '/')),
        0, 0, dataOffset + 8, dataOffset, (short)1, handler);

        if(type == 0){
            Throwable error = (Throwable)VM.getObject(env + envThrowable);
            VM.setPointer(env + envThrowable, 0);
            throw new RuntimeException("Failed to extend " + superClass.getName(), error);
        }

        VM.setPointer(type + classSuper, parent);
        //classes with special fields are scanned by a function instead of a bitmap, which has to be inherited
        if((VM.getPointer(parent + classGc) & 3) == 2) VM.setPointer(type + classGc, VM.getPointer(parent + classGc));

        for(int i = interfaces.length - 1; i >= 0; i--){
            long node = VM.allocateMemoryUncollectable(16);
            VM.setPointer(node, VM.getPointer(type + classInterfaces));
            VM.setPointer(node + 8, VM.getObjectAddress(interfaces[i]));
            VM.setPointer(type + classInterfaces, node);
        }

        long proxy = 0;
        for(long method = VM.getPointer(type + classMethods); method != 0; method = VM.getPointer(method)){
            proxy = VM.getPointer(method + methodImpl);
            //the size is not used for proxies, store the index in it
            VM.setInt(method + methodCodeSize, indices.get(signature(method)));
        }
        VM.setPointer(type + classInterfaceTables, createInterfaceTables(superClass, allInterfaces, indices, proxy));

        Class<?> result = (Class<?>)VM.castAddressToObject(type);
        overrides.put(result, types);
        return result;
    }

    @Override
    public Object newInstance(Class<?> adapterClass, Constructor<?> constructor, Object[] args, Handler handler){
        MethodTypes[] types;
        synchronized(this){
            types = overrides.get(adapterClass);
        }

        Object result = VM.allocateObject(adapterClass);
        VM.setObject(instanceAddress(VM.getObjectAddress(result)), new Instance(handler, types));
        invokeDirect(constructor, constructor.getParameterTypes(), result, args);
        return result;
    }

    @Override
    public Object invokeSuper(Object adapter, Method method, Object[] args){
        return invokeDirect(method, method.getParameterTypes(), adapter, args);
    }

    /** Called by RoboVM for every call of an override. The arguments are pointers to the structs of RoboVM. */
    @Callback
    private static void handle(@Pointer long env, @Pointer long adapter, @Pointer long method, @Pointer long args, @Pointer long result){
        try{
            Instance instance = (Instance)VM.getObject(instanceAddress(adapter));
            int index = VM.getInt(method + methodCodeSize);
            MethodTypes override = instance.overrides[index];

            Object[] values = new Object[override.params.length];
            for(int i = 0; i < values.length; i++){
                values[i] = read(args + i * 8L, override.params[i]);
            }
            write(result, override.result, instance.handler.invoke(VM.castAddressToObject(adapter), index, values));
        }catch(Throwable t){
            //exceptions can't leave this method, as RoboVM has to clean up first; it throws this one afterwards
            rvmThrow(env, VM.getObjectAddress(t));
        }
    }

    /** Calls this exact method or constructor, even if the receiver overrides it. */
    private Object invokeDirect(Member member, Class<?>[] params, Object receiver, Object[] args){
        try{
            long method;
            synchronized(direct){
                Long cached = direct.get(member);
                if(cached == null){
                    //RoboVM doesn't look for overrides of private methods
                    cached = copyMethod(pointer(member));
                    VM.setInt(cached + methodAccess, VM.getInt(cached + methodAccess) | Modifier.PRIVATE);
                    direct.put(member, cached);
                }
                method = cached;
            }
            return invoke.invoke(null, method, params, receiver, args);
        }catch(Exception e){
            throw Context.throwAsScriptRuntimeEx(e);
        }
    }

    /** Copies a class and its superclasses with only the methods that are overridden, since a proxy overrides all of them. */
    private long copyClass(Class<?> type, ObjectIntMap<String> indices){
        if(type == null) return 0;
        long result = VM.allocateMemory(classSize);
        VM.memcpy(result, VM.getObjectAddress(type), classSize);
        VM.setPointer(result + classSuper, copyClass(type.getSuperclass(), indices));
        VM.setPointer(result + classInterfaceTables, VM.allocateMemory(16));
        VM.setPointer(result + classInterfaces, 0);
        VM.setPointer(result + classMethods, 0);
        copyMethods(type, result, indices);
        return result;
    }

    private void copyMethods(Class<?> type, long target, ObjectIntMap<String> indices){
        for(long method = methods(type); method != 0; method = VM.getPointer(method)){
            if((VM.getInt(method + methodAccess) & (Modifier.STATIC | Modifier.PRIVATE)) != 0 || !indices.containsKey(signature(method))) continue;

            long copy = copyMethod(method);
            //protected methods are ignored by proxies
            VM.setInt(copy + methodAccess, Modifier.PUBLIC);
            if(type.isInterface()) VM.setInt(copy + methodIndex, -1);
            VM.setPointer(copy, VM.getPointer(target + classMethods));
            VM.setPointer(target + classMethods, copy);
        }
    }

    private static long copyMethod(long method){
        long result = VM.allocateMemoryUncollectable(methodSize);
        VM.memcpy(result, method, methodSize);
        return result;
    }

    /** @return the types of the superclass with the ones of the interfaces added, for instanceof and casts. */
    private static long createTypeInfo(long parent, Class<?>[] interfaces){
        long base = VM.getPointer(parent + classTypeInfo);
        int count = VM.getInt(base + typeInterfaces), size = typeSize + (VM.getInt(base + typeClasses) + count) * 4, added = 0;
        for(Class<?> i : interfaces) added += VM.getInt(VM.getPointer(VM.getObjectAddress(i) + classTypeInfo) + typeInterfaces);

        long result = VM.allocateMemoryAtomic(size + added * 4);
        VM.memcpy(result, base, size);
        VM.setInt(result + typeInterfaces, count + added);

        long position = result + size;
        for(Class<?> i : interfaces){
            long info = VM.getPointer(VM.getObjectAddress(i) + classTypeInfo);
            int length = VM.getInt(info + typeInterfaces) * 4;
            VM.memcpy(position, info + typeSize, length);
            position += length;
        }
        return result;
    }

    /** @return the tables used to call methods through each interface. */
    private static long createInterfaceTables(Class<?> superClass, Seq<Class<?>> interfaces, ObjectIntMap<String> indices, long proxy){
        long inherited = VM.getPointer(VM.getObjectAddress(superClass) + classInterfaceTables);
        Seq<Class<?>> used = interfaces.select(i -> VM.getChar(VM.getPointer(VM.getObjectAddress(i) + classTable)) > 0);
        if(used.isEmpty()) return inherited;

        long result = VM.allocateMemory(16 + used.size * 8);
        VM.setChar(result, (char)used.size);

        for(int i = 0; i < used.size; i++){
            long type = VM.getObjectAddress(used.get(i)), info = VM.getPointer(type + classTypeInfo), base = 0;
            for(int j = 0; j < VM.getChar(inherited); j++){
                long table = VM.getPointer(inherited + 16 + j * 8L);
                if(VM.getPointer(table) == info) base = table + 8;
            }
            boolean added = base == 0;
            if(added) base = VM.getPointer(type + classTable);

            int size = 8 + VM.getChar(base) * 8;
            long table = VM.allocateMemory(8 + size);
            VM.setPointer(table, info);
            VM.memcpy(table + 8, base, size);

            for(long method = methods(used.get(i)); method != 0; method = VM.getPointer(method)){
                int index = VM.getInt(method + methodIndex);
                if(index < 0) continue;

                String signature = signature(method);
                long impl = indices.containsKey(signature) ? proxy : added ? findImpl(superClass, interfaces, signature) : 0;
                if(impl != 0) VM.setPointer(table + 16 + index * 8L, impl);
            }

            VM.setPointer(result + 16 + i * 8L, table);
            //this is the last used table, which is never null
            if(i == 0) VM.setPointer(result + 8, table);
        }
        return result;
    }

    private static long findImpl(Class<?> superClass, Seq<Class<?>> interfaces, String signature){
        for(Class<?> c = superClass; c != null; c = c.getSuperclass()){
            long impl = findImpl(c, signature);
            if(impl != 0) return impl;
        }
        for(Class<?> i : interfaces){
            long impl = findImpl(i, signature);
            if(impl != 0) return impl;
        }
        return 0;
    }

    private static long findImpl(Class<?> type, String signature){
        for(long method = methods(type); method != 0; method = VM.getPointer(method)){
            int access = VM.getInt(method + methodAccess);
            if(Modifier.isPublic(access) && !Modifier.isStatic(access) && !Modifier.isAbstract(access) && signature(method).equals(signature)){
                long sync = VM.getPointer(method + methodSyncImpl);
                return sync != 0 ? sync : VM.getPointer(method + methodImpl);
            }
        }
        return 0;
    }

    private static void addInterface(Class<?> type, Seq<Class<?>> out){
        if(!out.addUnique(type)) return;
        for(Class<?> i : type.getInterfaces()) addInterface(i, out);
    }

    /** @return the first method of a class, which points to the next one. */
    private static long methods(Class<?> type){
        //methods are only loaded when something needs them
        type.getDeclaredMethods();
        return VM.getPointer(VM.getObjectAddress(type) + classMethods);
    }

    /** @return the name and parameters of a method. The return type is excluded, as it may be different in a superclass. */
    private static String signature(long method){
        String desc = VM.newStringUTF(VM.getPointer(method + methodDesc));
        return VM.newStringUTF(VM.getPointer(method + methodName)) + desc.substring(0, desc.indexOf(')') + 1);
    }

    private long pointer(Member member){
        try{
            return (member instanceof Method ? methodPointer : constructorPointer).getLong(member);
        }catch(IllegalAccessException e){
            throw new RuntimeException(e);
        }
    }

    private static long instanceAddress(long adapter){
        return adapter + VM.getInt(VM.getPointer(adapter) + classDataOffset);
    }

    private static Object read(long address, Class<?> type){
        if(!type.isPrimitive()) return VM.getObject(address);
        if(type == boolean.class) return VM.getBoolean(address);
        if(type == int.class) return VM.getInt(address);
        if(type == float.class) return VM.getFloat(address);
        if(type == double.class) return VM.getDouble(address);
        if(type == long.class) return VM.getLong(address);
        if(type == short.class) return VM.getShort(address);
        if(type == byte.class) return VM.getByte(address);
        return VM.getChar(address);
    }

    private static void write(long address, Class<?> type, Object value){
        if(type == void.class) return;
        if(!type.isPrimitive()) VM.setObject(address, value);
        else if(type == boolean.class) VM.setBoolean(address, (boolean)value);
        else if(type == int.class) VM.setInt(address, (int)value);
        else if(type == float.class) VM.setFloat(address, (float)value);
        else if(type == double.class) VM.setDouble(address, (double)value);
        else if(type == long.class) VM.setLong(address, (long)value);
        else if(type == short.class) VM.setShort(address, (short)value);
        else if(type == byte.class) VM.setByte(address, (byte)value);
        else VM.setChar(address, (char)value);
    }

    /** The types of an overridden method. */
    private static class MethodTypes{
        final Class<?>[] params;
        final Class<?> result;

        MethodTypes(Method method){
            params = method.getParameterTypes();
            result = method.getReturnType();
        }
    }

    /** Stored in the extra field of each adapter. */
    private static class Instance{
        final Handler handler;
        final MethodTypes[] overrides;

        Instance(Handler handler, MethodTypes[] overrides){
            this.handler = handler;
            this.overrides = overrides;
        }
    }
}
