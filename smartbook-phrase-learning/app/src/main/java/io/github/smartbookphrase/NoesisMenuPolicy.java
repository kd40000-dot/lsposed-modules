package io.github.smartbookphrase;

import java.util.List;

/** Add an option to the host's mutable list builder without replacing its identity or type. */
public final class NoesisMenuPolicy {
    private NoesisMenuPolicy(){}
    @SuppressWarnings("unchecked")
    public static boolean appendNative(Object builder,Class<?> expectedType,Object entry){
        if(expectedType==null || !expectedType.isInstance(builder) || !(builder instanceof List) || entry==null)
            return false;
        return ((List<Object>)builder).add(entry);
    }
}
