/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.privacy;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.AppenderControl;
import org.apache.logging.log4j.core.config.AppenderRef;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.message.SimpleMessage;
import org.apache.logging.log4j.spi.MutableThreadContextStack;
import org.apache.logging.log4j.util.SortedArrayStringMap;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;

public final class LogPrivacy implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        if (!(LogManager.getContext(false) instanceof LoggerContext context)) return;
        var config = context.getConfiguration();
        config.getLoggers().values().forEach(LogPrivacy::wrap);
        wrap(config.getRootLogger());
        context.updateLoggers();
    }

    private static void wrap(LoggerConfig logger) {
        for (Appender appender : List.copyOf(logger.getAppenders().values())) {
            if (appender instanceof RedactingAppender) continue;
            AppenderRef ref = logger.getAppenderRefs().stream()
                .filter(candidate -> candidate.getRef().equals(appender.getName())).findFirst().orElse(null);
            var wrapper = new RedactingAppender(appender);
            wrapper.start();
            logger.removeAppender(appender.getName());
            logger.addAppender(wrapper, ref == null ? null : ref.getLevel(), ref == null ? null : ref.getFilter());
        }
    }

    private static final class RedactingAppender extends AbstractAppender {
        private final AppenderControl delegate;

        private RedactingAppender(Appender target) {
            super(target.getName(), null, null, target.ignoreExceptions(), Property.EMPTY_ARRAY);
            delegate = new AppenderControl(target, null, null);
        }

        @Override
        public void append(LogEvent event) {
            String formatted = event.getMessage().getFormattedMessage();
            if (event.getThrown() != null) {
                var stack = new StringWriter();
                event.getThrown().printStackTrace(new PrintWriter(stack));
                formatted += "\n" + stack;
            } else if (event.getThrownProxy() != null) {
                formatted += "\n" + event.getThrownProxy().getExtendedStackTraceAsString();
            }

            var cleanContext = new SortedArrayStringMap();
            for (Map.Entry<String, String> entry : event.getContextData().toMap().entrySet()) {
                cleanContext.putValue(PrivacyRedactor.redact(entry.getKey()), PrivacyRedactor.redact(entry.getValue()));
            }
            cleanContext.freeze();
            var cleanStack = new MutableThreadContextStack(event.getContextStack().asList().stream().map(PrivacyRedactor::redact).toList());
            cleanStack.freeze();
            delegate.callAppender(new Log4jLogEvent.Builder(event)
                .setMessage(new SimpleMessage(PrivacyRedactor.redact(formatted)))
                .setThreadName(PrivacyRedactor.redact(event.getThreadName()))
                .setContextData(cleanContext)
                .setContextStack(cleanStack)
                .setThrown(null)
                .setThrownProxy(null)
                .build());
        }
    }
}
