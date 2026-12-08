package dev.busbooking.utils;

/**
 * (C) 2026 gkvndev, All rights reserved.
 * Originally from CoralRift (dev.gkvn.coralrift), the author's personal project.
 * Do not use, copy or redistribute outside of this project without permission.
 */
@FunctionalInterface
public interface CheckedConsumer<T> {
	/**
	 * Performs this operation on the given argument.
	 *
	 * @param t the input argument
	 */
	void accept(T t) throws Exception;
}