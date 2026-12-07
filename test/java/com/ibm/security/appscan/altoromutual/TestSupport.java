package com.ibm.security.appscan.altoromutual;

import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;

import javax.servlet.ServletContext;
import javax.servlet.http.HttpServletRequest;

import org.apache.commons.codec.binary.Base64;

import com.ibm.security.appscan.altoromutual.util.ServletUtil;

/**
 * Shared helpers for unit tests: API bearer tokens, fake servlet objects and app properties.
 * The embedded Derby DB lives under ${user.home}/altoro, which the Gradle test task points at build/test-home.
 */
public final class TestSupport {

	private TestSupport() {
	}

	/** Same token format LoginAPI issues: base64(base64(user):base64(pass):random) */
	public static String bearer(String username, String password) {
		String inner = Base64.encodeBase64String(username.getBytes()) + ":"
				+ Base64.encodeBase64String(password.getBytes()) + ":unit-test";
		return "Bearer " + Base64.encodeBase64String(inner.getBytes());
	}

	/** Fake request exposing only the Authorization header and a ServletContext rooted at webRoot */
	public static HttpServletRequest request(final String authorization, final File webRoot) {
		final ServletContext context = (ServletContext) Proxy.newProxyInstance(
				TestSupport.class.getClassLoader(), new Class<?>[] { ServletContext.class },
				new InvocationHandler() {
					@Override
					public Object invoke(Object proxy, Method method, Object[] args) {
						if ("getRealPath".equals(method.getName()))
							return webRoot == null ? null : new File(webRoot, (String) args[0]).getPath();
						return defaultValue(method.getReturnType());
					}
				});

		return (HttpServletRequest) Proxy.newProxyInstance(
				TestSupport.class.getClassLoader(), new Class<?>[] { HttpServletRequest.class },
				new InvocationHandler() {
					@Override
					public Object invoke(Object proxy, Method method, Object[] args) {
						if ("getHeader".equals(method.getName()) && "Authorization".equalsIgnoreCase((String) args[0]))
							return authorization;
						if ("getServletContext".equals(method.getName()))
							return context;
						return defaultValue(method.getReturnType());
					}
				});
	}

	/** Replace app.properties values for a test; pass null to clear all */
	public static void setProperties(String... keyValues) {
		if (keyValues == null) {
			ServletUtil.demoProperties = null;
			return;
		}
		HashMap<String, String> props = new HashMap<String, String>();
		for (int i = 0; i + 1 < keyValues.length; i += 2)
			props.put(keyValues[i], keyValues[i + 1]);
		ServletUtil.demoProperties = props;
	}

	private static Object defaultValue(Class<?> type) {
		if (!type.isPrimitive())
			return null;
		if (type == boolean.class)
			return Boolean.FALSE;
		if (type == void.class)
			return null;
		if (type == char.class)
			return Character.valueOf('\0');
		if (type == long.class)
			return Long.valueOf(0L);
		if (type == float.class)
			return Float.valueOf(0f);
		if (type == double.class)
			return Double.valueOf(0d);
		return Integer.valueOf(0); // byte, short, int
	}
}
