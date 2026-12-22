package org.aksw.jena.resourceviews.codegen.parse;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A type as written in source, split into its raw (non-generic) name and generic type arguments.
 *
 * <p>This is a deliberately simple syntax-level representation - it handles the shapes that occur in resource view
 * accessors ({@code Set<Vessel>}, {@code Map<String, List<X>>}, plain names, qualified names) without pretending to
 * be a full type system.</p>
 */
public record TypeNameInfo(String asWritten, String rawName, List<TypeNameInfo> typeArgs) {

	/**
	 * Parses a type reference of the form {@code Name<A, B>} (braces balanced, nesting allowed).
	 */
	public static TypeNameInfo parse(String s) {
		String t = s.trim();
		int open = indexOfTopLevel(t, '<');
		if(open < 0) {
			return new TypeNameInfo(t, t, List.of());
		}
		String raw = t.substring(0, open).trim();
		String argsStr = t.substring(open + 1, matchingBracket(t, open)).trim();
		List<TypeNameInfo> args = splitTopLevel(argsStr).stream()
				.map(TypeNameInfo::parse)
				.toList();
		return new TypeNameInfo(t, raw, args);
	}

	private static int indexOfTopLevel(String s, char c) {
		int depth = 0;
		for(int i = 0; i < s.length(); ++i) {
			char ch = s.charAt(i);
			if(ch == '<') {
				if(depth == 0 && c == '<') {
					return i;
				}
				depth++;
			} else if(ch == '>') {
				depth--;
			}
		}
		return -1;
	}

	private static int matchingBracket(String s, int open) {
		int depth = 0;
		for(int i = open; i < s.length(); ++i) {
			char ch = s.charAt(i);
			if(ch == '<') {
				depth++;
			} else if(ch == '>') {
				depth--;
				if(depth == 0) {
					return i;
				}
			}
		}
		throw new IllegalArgumentException("Unbalanced < in type: " + s);
	}

	private static List<String> splitTopLevel(String s) {
		List<String> result = new ArrayList<>();
		int depth = 0;
		StringBuilder sb = new StringBuilder();
		for(char ch : s.toCharArray()) {
			if(ch == '<') {
				depth++;
			} else if(ch == '>') {
				depth--;
			}
			if(ch == ',' && depth == 0) {
				result.add(sb.toString());
				sb.setLength(0);
			} else {
				sb.append(ch);
			}
		}
		String rest = sb.toString().trim();
		if(!rest.isEmpty()) {
			result.add(rest);
		}
		return result;
	}

	/** The simple (leftmost-after-last-dot... i.e. last) identifier segment of the raw name, e.g. {@code Set}. */
	public String simpleName() {
		int dot = rawName.lastIndexOf('.');
		String result = dot < 0 ? rawName : rawName.substring(dot + 1);
		return stripArrayMarker(result);
	}

	/** True if the raw name is fully qualified (contains a package-indicating dot). */
	public boolean isQualified() {
		return rawName.contains(".");
	}

	/** The single generic type argument, or empty for non-generic references. */
	public Optional<TypeNameInfo> soleTypeArg() {
		return typeArgs.size() == 1 ? Optional.of(typeArgs.get(0)) : Optional.empty();
	}

	private static String stripArrayMarker(String s) {
		String r = s;
		while(r.endsWith("[]")) {
			r = r.substring(0, r.length() - 2);
		}
		return r;
	}

	/** All raw names referenced by this type and its type arguments (recursively), in order of appearance. */
	public List<String> allRawNames() {
		List<String> result = new ArrayList<>();
		result.add(rawName);
		for(TypeNameInfo arg : typeArgs) {
			result.addAll(arg.allRawNames());
		}
		return result;
	}

}