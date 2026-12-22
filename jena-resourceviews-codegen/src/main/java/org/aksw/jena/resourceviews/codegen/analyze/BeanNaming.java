package org.aksw.jena.resourceviews.codegen.analyze;

/**
 * Bean-property naming shared with the runtime. This is a source-side mirror of
 * {@code org.aksw.jenax.reprogen.shared.AnnotationUtils.deriveBeanPropertyName} - keep both in sync:
 * strip a leading get/set/is prefix (first match in that order wins), keep the prefix itself when nothing
 * remains, then apply JavaBeans decapitalization.
 */
public final class BeanNaming {

	private BeanNaming() {
	}

	public static String deriveBeanPropertyName(String methodName) {
		String result = null;
		for(String prefix : new String[] {"get", "set", "is"}) {
			if(methodName.startsWith(prefix)) {
				result = methodName.substring(prefix.length());
				if(result.isEmpty()) {
					result = prefix;
				}
				break;
			}
		}
		if(result == null) {
			result = methodName;
		}
		return decapitalize(result);
	}

	/** Mirror of {@code java.beans.Introspector.decapitalize}. */
	public static String decapitalize(String name) {
		if(name == null || name.isEmpty()) {
			return name;
		}
		if(name.length() > 1 && Character.isUpperCase(name.charAt(0)) && Character.isUpperCase(name.charAt(1))) {
			// Two initial capitals are preserved as-is ("URL" stays "URL")
			return name;
		}
		return Character.toLowerCase(name.charAt(0)) + name.substring(1);
	}

	/**
	 * Turns a bean property name into a valid, non-colliding Java identifier fragment for generated members.
	 */
	public static String toIdentifierFragment(String beanPropertyName) {
		StringBuilder sb = new StringBuilder();
		for(char c : beanPropertyName.toCharArray()) {
			sb.append(Character.isJavaIdentifierPart(c) ? c : '_');
		}
		String result = sb.toString();
		if(result.isEmpty() || !Character.isJavaIdentifierStart(result.charAt(0))) {
			result = "_" + result;
		}
		return result;
	}
}