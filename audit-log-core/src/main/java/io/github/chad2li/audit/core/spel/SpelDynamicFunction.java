package io.github.chad2li.audit.core.spel;

/**
 * 由 SpEL 沙箱统一调度、方法名在运行期解析的函数对象（如 {@code #collector.foo(...)}）。
 * 与普通函数对象共用白名单解析与原子注册机制。
 */
public interface SpelDynamicFunction {
    Object invoke(String method, Object[] arguments);
}
