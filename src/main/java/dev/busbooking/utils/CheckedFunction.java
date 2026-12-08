package dev.busbooking.utils;

/**
 * (C) 2026 gkvndev, All rights reserved.
 * Originally from CoralRift (dev.gkvn.coralrift), the author's personal project.
 * Do not use, copy or redistribute outside of this project without permission.
 */
@FunctionalInterface
public interface CheckedFunction<T, R> {
	/**
	 * Applies this function to the given argument.
	 *
	 * @param t the function argument
	 * @return the function result
	 */
	R apply(T t) throws Exception;
}