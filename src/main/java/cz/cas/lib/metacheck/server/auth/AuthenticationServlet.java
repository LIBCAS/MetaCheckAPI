package cz.cas.lib.metacheck.server.auth;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.json.JSONObject;

/** Same public bootstrap and authenticated login check as ProArc. */
public final class AuthenticationServlet extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException, ServletException {
        JSONObject json = new JSONObject().put("mode", "keycloak");
        if ("/isLogged".equals(req.getServletPath())) {
            json.put("state", "logged").put("login", req.getUserPrincipal().getName());
        } else {
            try {
                MetacheckConfiguration config = MetacheckConfigurationFactory.getInstance().defaultInstance();
                json.put("issuer", config.getString("keycloak.issuer").trim());
                json.put("clientId", config.getString("keycloak.clientId").trim());
            } catch (MetacheckConfigurationException e) {
                throw new ServletException(e);
            }
        }
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");
        resp.getWriter().print(json);
    }
}
