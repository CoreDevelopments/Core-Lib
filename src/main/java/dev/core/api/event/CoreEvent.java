package dev.core.api.event;

import java.lang.reflect.Array;
import java.util.Arrays;

/**
 * A tiny copy-on-write event.
 *
 * <p>Invokers are cached arrays, so firing an event does not allocate. Register
 * and unregister are thread safe; firing is safe from any thread.
 *
 * @param <T> the listener type
 */
public final class CoreEvent<T> {
	/** Builds the invoker that fans out to all listeners. */
	@FunctionalInterface
	public interface InvokerFactory<T> {
		T create(T[] listeners);
	}

	private final Class<T> listenerType;
	private final T[] empty;
	private volatile T[] listeners;
	private final T invoker;

	private CoreEvent(Class<T> listenerType, InvokerFactory<T> factory) {
		this.listenerType = listenerType;
		this.empty = (T[]) Array.newInstance(listenerType, 0);
		this.listeners = empty;
		this.invoker = factory.create(this.listeners);
	}

	/**
	 * Creates an event.
	 *
	 * @param listenerType the listener class, used for the array type
	 * @param factory      builds the invoker from the current listener array
	 * @param <T>          the listener type
	 * @return the event
	 */
	public static <T> CoreEvent<T> create(Class<T> listenerType, InvokerFactory<T> factory) {
		return new CoreEvent<>(listenerType, factory);
	}

	/** @return the invoker to call when the event fires */
	public T invoker() {
		return invoker;
	}

	/**
	 * Adds a listener.
	 *
	 * @param listener the listener
	 */
	public synchronized void register(T listener) {
		if (listener == null) {
			throw new IllegalArgumentException("listener must not be null");
		}

		T[] current = listeners;
		T[] next = Arrays.copyOf(current, current.length + 1);
		next[current.length] = listener;
		listeners = next;
	}

	/**
	 * Removes a listener.
	 *
	 * @param listener the listener
	 */
	public synchronized void unregister(T listener) {
		T[] current = listeners;
		int index = -1;

		for (int i = 0; i < current.length; i++) {
			if (current[i] == listener) {
				index = i;
				break;
			}
		}

		if (index < 0) {
			return;
		}

		T[] next = (T[]) Array.newInstance(listenerType, current.length - 1);
		System.arraycopy(current, 0, next, 0, index);
		System.arraycopy(current, index + 1, next, index, current.length - index - 1);
		listeners = next;
	}

	/** @return the number of registered listeners */
	public int listenerCount() {
		return listeners.length;
	}

	/** @return a snapshot of the listeners */
	public T[] listeners() {
		return listeners.clone();
	}
}
