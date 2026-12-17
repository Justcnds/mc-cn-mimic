package com.cnmimic.shell;

import java.net.URL;
import java.net.URLClassLoader;

public final class ChildFirstHotLoader extends URLClassLoader {
    public ChildFirstHotLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    @Override
    protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (name.startsWith("com.cnmimic.hot.")) {
            Class<?> c = findLoadedClass(name);
            if (c == null) c = findClass(name);
            if (resolve) resolveClass(c);
            return c;
        }
        return super.loadClass(name, resolve);
    }
}
