package cz.cas.lib.metacheck.server;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.utils.ServerHttpUtils;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class MetacheckServletConfiguration implements ServletContextListener, Filter {

    public static final String PROPERTY_APP_HOME = MetacheckConfiguration.PROPERTY_APP_HOME;

    private static final Logger LOG = LogManager.getLogger(MetacheckServletConfiguration.class);

    private MetacheckInitializer initializer;

    @Override
    public void contextInitialized(ServletContextEvent sce) {
        Map<String, String> env = new HashMap<>();
        readServletParameter(PROPERTY_APP_HOME, sce.getServletContext(), env);
        initializer = MetacheckInitializer.getInstance();
        initializer.start(env);
    }

    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        if (initializer != null) {
            initializer.destroy();
            initializer = null;
        }
    }

    private static void readServletParameter(String name, ServletContext ctx, Map<String, String> env) {
        String val = ctx.getInitParameter(name);
        if (val != null) {
            LOG.info("Init parameter {}: {}", name, val);
            env.put(name, val);
        }
    }

    @Override
    public void init(FilterConfig filterConfig) {
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (request instanceof HttpServletRequest httpRequest && response instanceof HttpServletResponse httpResponse) {
            ServerHttpUtils.addCorsHeaders(httpRequest, httpResponse);
            if (ServerHttpUtils.METHOD_OPTIONS.equalsIgnoreCase(httpRequest.getMethod())) {
                httpResponse.setStatus(HttpServletResponse.SC_NO_CONTENT);
                return;
            }
        }

        try {
            MetacheckInitializer.getInstance().isReady();
        } catch (Exception ex) {
            LOG.error("Metacheck initialization failed", ex);
            ((HttpServletResponse) response).sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE,
                    "Service Unavailable. See server log.");
            return;
        }
        chain.doFilter(request, response);
    }

    @Override
    public void destroy() {
    }
}
