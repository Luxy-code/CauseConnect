
package server;
import dao.SavedCauseDAO;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import dao.CampaignDAO;
import dao.CampaignUpdateDAO;
import dao.ContributionDAO;
import dao.UserDAO;
import database.DBConnection;
import model.Campaign;
import model.CampaignUpdate;
import model.Contribution;
import model.User;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

public class CauseConnectServer {
    private static final SavedCauseDAO savedCauseDAO = new SavedCauseDAO();
    private static final Gson gson = new GsonBuilder()
            .setDateFormat("yyyy-MM-dd HH:mm:ss")
            .create();

    private static final UserDAO userDAO = new UserDAO();
    private static final CampaignDAO campaignDAO = new CampaignDAO();
    private static final ContributionDAO contributionDAO = new ContributionDAO();
    private static final CampaignUpdateDAO updateDAO = new CampaignUpdateDAO();

    private static final Map<String, User> sessions = new ConcurrentHashMap<>();

    static User getAuthenticatedUser(HttpExchange exchange) {
        String authHeader = exchange.getRequestHeaders().getFirst("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }

        String token = authHeader.substring(7);
        return sessions.get(token);
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(
                System.getenv().getOrDefault("PORT", "8080")
        );

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/saved-causes", new SavedCauseHandler());
        server.createContext("/api/auth", new AuthHandler());
        server.createContext("/api/campaigns", new CampaignHandler());
        server.createContext("/api/contributions", new ContributionHandler());
        server.createContext("/api/updates", new CampaignUpdateHandler());
        server.createContext("/api/users", new UserHandler());
        server.createContext("/api/stats", new StatsHandler());
        server.createContext("/api/notifications", new NotificationHandler());
        server.createContext("/", new StaticFileHandler());

        server.setExecutor(Executors.newFixedThreadPool(16));
        server.start();

        System.out.println("==================================================");
        System.out.println("  CauseConnect Backend Server Running!");
        System.out.println("  URL: http://localhost:" + port);
        System.out.println("  API: http://localhost:" + port + "/api");
        System.out.println("==================================================");
    }

    static void setCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Methods",
                "GET, POST, PUT, DELETE, OPTIONS, HEAD"
        );
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Headers",
                "Content-Type, Authorization, X-Requested-With, Accept"
        );
        exchange.getResponseHeaders().set("Access-Control-Max-Age", "86400");
    }

    private static void sendJson(HttpExchange exchange, int status, Object data)
            throws IOException {

        setCorsHeaders(exchange);

        byte[] bytes = gson.toJson(data).getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json; charset=UTF-8"
        );

        exchange.sendResponseHeaders(status, bytes.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static void sendError(HttpExchange exchange, int status, String message)
            throws IOException {

        JsonObject error = new JsonObject();
        error.addProperty("success", false);
        error.addProperty("error", message);

        sendJson(exchange, status, error);
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        try (InputStream input = exchange.getRequestBody();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            byte[] buffer = new byte[4096];
            int length;

            while ((length = input.read(buffer)) != -1) {
                output.write(buffer, 0, length);
            }

            return output.toString(StandardCharsets.UTF_8);
        }
    }

    private static JsonObject parseJsonObject(HttpExchange exchange)
            throws IOException {

        String body = readBody(exchange);

        if (body == null || body.trim().isEmpty()) {
            return new JsonObject();
        }

        try {
            return JsonParser.parseString(body).getAsJsonObject();
        } catch (Exception e) {
            return new JsonObject();
        }
    }

    private static Map<String, String> parseQueryParams(String query) {
        Map<String, String> params = new HashMap<>();

        if (query == null || query.isEmpty()) {
            return params;
        }

        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);

            if (parts.length == 2) {
                params.put(
                        URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        URLDecoder.decode(parts[1], StandardCharsets.UTF_8)
                );
            } else if (parts.length == 1) {
                params.put(
                        URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        ""
                );
            }
        }

        return params;
    }

    static class AuthHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            setCorsHeaders(exchange);

            String method = exchange.getRequestMethod();

            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            String path = exchange.getRequestURI().getPath();

            if (path.endsWith("/google") && "POST".equalsIgnoreCase(method)) {
                JsonObject json = parseJsonObject(exchange);

                String idToken = json.has("credential")
                        ? json.get("credential").getAsString()
                        : "";

                String role = json.has("role")
                        ? json.get("role").getAsString().trim().toUpperCase()
                        : "CONTRIBUTOR";

                if (idToken.isEmpty()) {
                    sendError(exchange, 400, "Google credential is required.");
                    return;
                }

                if (!"CREATOR".equals(role) && !"CONTRIBUTOR".equals(role)) {
                    sendError(exchange, 400, "Invalid registration role.");
                    return;
                }

                HttpURLConnection connection = null;

                try {
                    String googleUrl =
                            "https://oauth2.googleapis.com/tokeninfo?id_token="
                                    + URLEncoder.encode(
                                            idToken,
                                            StandardCharsets.UTF_8
                                    );

                    connection = (HttpURLConnection)
                            new URL(googleUrl).openConnection();

                    connection.setRequestMethod("GET");
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(10000);

                    int responseCode = connection.getResponseCode();

                    if (responseCode != 200) {
                        sendError(exchange, 401, "Google authentication failed.");
                        return;
                    }

                    String responseBody;

                    try (InputStream input = connection.getInputStream()) {
                        responseBody = new String(
                                input.readAllBytes(),
                                StandardCharsets.UTF_8
                        );
                    }

                    JsonObject googleData = JsonParser.parseString(responseBody)
                            .getAsJsonObject();

                    String googleClientId =
                            "1069374843702-s0ru2l9len575an09fef6osbia17oih6.apps.googleusercontent.com";

                    String audience = googleData.has("aud")
                            ? googleData.get("aud").getAsString()
                            : "";

                    String issuer = googleData.has("iss")
                            ? googleData.get("iss").getAsString()
                            : "";

                    String email = googleData.has("email")
                            ? googleData.get("email").getAsString()
                                    .trim().toLowerCase()
                            : "";

                    boolean emailVerified = googleData.has("email_verified")
                            && googleData.get("email_verified").getAsBoolean();

                    long expiry = googleData.has("exp")
                            ? googleData.get("exp").getAsLong()
                            : 0;

                    if (!googleClientId.equals(audience)
                            || (!"accounts.google.com".equals(issuer)
                            && !"https://accounts.google.com".equals(issuer))
                            || !emailVerified
                            || expiry <= System.currentTimeMillis() / 1000
                            || email.isEmpty()) {

                        sendError(exchange, 401,
                                "Invalid or unverified Google account.");
                        return;
                    }

                    User user = userDAO.getUserByEmail(email);

                    if (user == null) {
                        String name = googleData.has("name")
                                ? googleData.get("name").getAsString()
                                : email.substring(0, email.indexOf("@"));

                        User newUser = new User(
                                name,
                                email,
                                UUID.randomUUID().toString(),
                                role
                        );

                        if (!userDAO.register(newUser)) {
                            sendError(exchange, 500,
                                    "Could not create your account.");
                            return;
                        }

                        user = userDAO.getUserByEmail(email);
                    }

                    if (user == null) {
                        sendError(exchange, 500,
                                "Could not retrieve your account.");
                        return;
                    }

                    if ("ADMIN".equalsIgnoreCase(user.getRole())) {
                        sendError(exchange, 403,
                                "Please use the Admin Portal to log in.");
                        return;
                    }

                    String token = UUID.randomUUID().toString();
                    sessions.put(token, user);

                    Map<String, Object> result = userToMap(user);
                    result.put("token", token);

                    sendJson(exchange, 200, result);

                } catch (Exception e) {
                    e.printStackTrace();
                    sendError(exchange, 500,
                            "Google sign-in could not be completed.");
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }

            } else if (path.endsWith("/login")
                    && "POST".equalsIgnoreCase(method)) {

                JsonObject json = parseJsonObject(exchange);

                String email = json.has("email")
                        ? json.get("email").getAsString().trim().toLowerCase()
                        : "";

                String password = json.has("password")
                        ? json.get("password").getAsString()
                        : "";

                User user = userDAO.login(email, password);

                if (user == null) {
                    sendError(exchange, 401, "Invalid email or password.");
                    return;
                }

                String token = UUID.randomUUID().toString();
                sessions.put(token, user);

                Map<String, Object> response = userToMap(user);
                response.put("token", token);

                sendJson(exchange, 200, response);

            } else if (path.endsWith("/register")
                    && "POST".equalsIgnoreCase(method)) {

                JsonObject json = parseJsonObject(exchange);

                String name = json.has("name")
                        ? json.get("name").getAsString().trim()
                        : "";

                String email = json.has("email")
                        ? json.get("email").getAsString().trim().toLowerCase()
                        : "";

                String password = json.has("password")
                        ? json.get("password").getAsString()
                        : "";

                String role = json.has("role")
                        ? json.get("role").getAsString().trim().toUpperCase()
                        : "CONTRIBUTOR";

                if (name.isEmpty() || email.isEmpty() || password.isEmpty()) {
                    sendError(exchange, 400,
                            "Name, email, and password are required.");
                    return;
                }

                if (!"CONTRIBUTOR".equals(role) && !"CREATOR".equals(role)) {
                    sendError(exchange, 400, "Invalid registration role.");
                    return;
                }

                if (userDAO.getUserByEmail(email) != null) {
                    sendError(exchange, 409,
                            "An account with this email already exists.");
                    return;
                }

                User newUser = new User(name, email, password, role);

                if (userDAO.register(newUser)) {
                    User registered = userDAO.getUserByEmail(email);

                    sendJson(
                            exchange,
                            201,
                            userToMap(registered != null ? registered : newUser)
                    );
                } else {
                    sendError(exchange, 500, "Registration failed.");
                }

            } else {
                sendError(exchange, 404, "Auth endpoint not found.");
            }
        }
    }

    static class CampaignHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            setCorsHeaders(exchange);

            String method = exchange.getRequestMethod();

            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            String path = exchange.getRequestURI().getPath();
            String subpath = path.substring("/api/campaigns".length());

            if (subpath.startsWith("/")) {
                subpath = subpath.substring(1);
            }

            String[] parts = subpath.isEmpty()
                    ? new String[0]
                    : subpath.split("/");

            if ("GET".equalsIgnoreCase(method)) {

                if (parts.length == 0) {
                    Map<String, String> query = parseQueryParams(
                            exchange.getRequestURI().getQuery()
                    );

                    String status = query.get("status");
                    String creatorIdStr = query.get("creator_id");

                    List<Campaign> list;

                    if (creatorIdStr != null && !creatorIdStr.isEmpty()) {
                        try {
                            list = campaignDAO.getCampaignsByCreatorId(
                                    Integer.parseInt(creatorIdStr)
                            );
                        } catch (NumberFormatException e) {
                            sendError(exchange, 400, "Invalid creator ID");
                            return;
                        }
                    } else {
                        list = campaignDAO.getAllCampaigns();
                    }

                    List<Map<String, Object>> result = new ArrayList<>();

                    for (Campaign campaign : list) {
                        if (status == null || status.isEmpty()
                                || campaign.getStatus().equalsIgnoreCase(status)) {
                            result.add(campaignToMap(campaign));
                        }
                    }

                    sendJson(exchange, 200, result);

                } else if (parts.length == 1) {
                    try {
                        int id = Integer.parseInt(parts[0]);
                        Campaign campaign = campaignDAO.getCampaignById(id);

                        if (campaign == null) {
                            sendError(exchange, 404, "Campaign not found");
                            return;
                        }

                        Map<String, Object> map = campaignToMap(campaign);

                        map.put(
                                "contributions_count",
                                contributionDAO.getContributionsByCampaignId(id).size()
                        );

                        map.put(
                                "updates_count",
                                updateDAO.getUpdatesByCampaign(id).size()
                        );

                        sendJson(exchange, 200, map);

                    } catch (NumberFormatException e) {
                        sendError(exchange, 400, "Invalid campaign ID");
                    }

                } else if (parts.length == 2
                        && "updates".equalsIgnoreCase(parts[1])) {

                    try {
                        sendJson(
                                exchange,
                                200,
                                updateDAO.getUpdatesByCampaign(
                                        Integer.parseInt(parts[0])
                                )
                        );
                    } catch (NumberFormatException e) {
                        sendError(exchange, 400, "Invalid campaign ID");
                    }

                } else {
                    sendError(exchange, 404, "Campaign endpoint not found.");
                }

            } else if ("POST".equalsIgnoreCase(method)) {

                User user = getAuthenticatedUser(exchange);

                if (user == null) {
                    sendError(exchange, 401, "Please login first.");
                    return;
                }

                if (!"CREATOR".equalsIgnoreCase(user.getRole())) {
                    sendError(exchange, 403,
                            "Only creators can create campaigns or post campaign updates.");
                    return;
                }

                if (parts.length == 0) {
                    JsonObject json = parseJsonObject(exchange);

                    if (!json.has("title") || !json.has("goal_amount")) {
                        sendError(exchange, 400,
                                "Title and goal amount are required.");
                        return;
                    }

                    String title = json.get("title").getAsString().trim();

                    String description = json.has("description")
                            ? json.get("description").getAsString().trim()
                            : "";

                    double goal = json.get("goal_amount").getAsDouble();

                    if (title.isEmpty() || !Double.isFinite(goal) || goal <= 0) {
                        sendError(exchange, 400,
                                "Enter a title and a positive goal amount.");
                        return;
                    }

                    Campaign campaign = new Campaign(
                            user.getUserId(),
                            title,
                            description,
                            goal,
                            "PENDING"
                    );

                    if (campaignDAO.addCampaign(campaign)) {
                        List<Campaign> mine =
                                campaignDAO.getCampaignsByCreatorId(user.getUserId());

                        Campaign createdCampaign = mine.isEmpty()
                                ? campaign
                                : mine.get(mine.size() - 1);

                        List<User> allUsers = userDAO.getAllUsers();

                        for (User admin : allUsers) {
                            if ("ADMIN".equalsIgnoreCase(admin.getRole())) {
                                createNotification(
                                        admin.getUserId(),
                                        "New Campaign Submitted",
                                        user.getName()
                                                + " submitted a new campaign: "
                                                + title,
                                        "NEW_CAMPAIGN",
                                        createdCampaign.getCampaignId()
                                );
                            }
                        }

                        sendJson(exchange, 201, campaignToMap(createdCampaign));
                    }

                } else if (parts.length == 2
                        && "updates".equalsIgnoreCase(parts[1])) {

                    try {
                        int id = Integer.parseInt(parts[0]);
                        Campaign campaign = campaignDAO.getCampaignById(id);

                        if (campaign == null) {
                            sendError(exchange, 404, "Campaign not found.");
                            return;
                        }

                        if (campaign.getCreatorId() != user.getUserId()) {
                            sendError(exchange, 403,
                                    "You can only post updates to your own campaigns.");
                            return;
                        }

                        JsonObject json = parseJsonObject(exchange);

                        String title = json.has("title")
                                ? json.get("title").getAsString().trim()
                                : "";

                        String message = json.has("message")
                                ? json.get("message").getAsString().trim()
                                : "";

                        if (title.isEmpty() || message.isEmpty()) {
                            sendError(exchange, 400,
                                    "Update title and message are required.");
                            return;
                        }

                        CampaignUpdate update = new CampaignUpdate(
                                id,
                                user.getUserId(),
                                title,
                                message
                        );

                        if (updateDAO.addUpdate(update)) {
                            sendJson(exchange, 201, update);
                        } else {
                            sendError(exchange, 500, "Failed to add update.");
                        }

                    } catch (NumberFormatException e) {
                        sendError(exchange, 400, "Invalid campaign ID.");
                    }

                } else {
                    sendError(exchange, 404, "Campaign endpoint not found.");
                }

            } else if ("PUT".equalsIgnoreCase(method)) {

                if (parts.length == 0) {
                    sendError(exchange, 400, "Campaign ID is required.");
                    return;
                }

                User user = getAuthenticatedUser(exchange);

                if (user == null) {
                    sendError(exchange, 401, "Please login first.");
                    return;
                }

                try {
                    int id = Integer.parseInt(parts[0]);

                    if (parts.length == 2
                            && "status".equalsIgnoreCase(parts[1])) {

                        if (!"ADMIN".equalsIgnoreCase(user.getRole())) {
                            sendError(exchange, 403,
                                    "Only admins can change campaign status.");
                            return;
                        }

                        JsonObject json = parseJsonObject(exchange);

                        String status = json.has("status")
                                ? json.get("status").getAsString()
                                        .trim().toUpperCase()
                                : "";

                        if (!Arrays.asList(
                                "APPROVED",
                                "REJECTED",
                                "PENDING"
                        ).contains(status)) {

                            sendError(exchange, 400, "Invalid campaign status.");
                            return;
                        }

                        if (campaignDAO.updateCampaignStatus(id, status)) {
                            Campaign campaign = campaignDAO.getCampaignById(id);

                            if (campaign != null) {
                                String title = status.equals("APPROVED")
                                        ? "Campaign Approved"
                                        : status.equals("REJECTED")
                                                ? "Campaign Rejected"
                                                : "Campaign Status Updated";

                                String message = "Your campaign '"
                                        + campaign.getTitle()
                                        + "' status has been changed to "
                                        + status + ".";

                                createNotification(
                                        campaign.getCreatorId(),
                                        title,
                                        message,
                                        "CAMPAIGN_STATUS",
                                        id
                                );
                            }

                            sendJson(
                                    exchange,
                                    200,
                                    Collections.singletonMap("status", status)
                            );

                        } else {
                            sendError(exchange, 404,
                                    "Campaign not found or status update failed.");
                        }

                    } else if (parts.length == 1) {

                        if (!"CREATOR".equalsIgnoreCase(user.getRole())) {
                            sendError(exchange, 403,
                                    "Only creators can edit campaigns.");
                            return;
                        }

                        Campaign campaign = campaignDAO.getCampaignById(id);

                        if (campaign == null) {
                            sendError(exchange, 404, "Campaign not found.");
                            return;
                        }

                        if (campaign.getCreatorId() != user.getUserId()) {
                            sendError(exchange, 403,
                                    "You can only edit your own campaigns.");
                            return;
                        }

                        if ("APPROVED".equalsIgnoreCase(campaign.getStatus())) {
                            sendError(exchange, 403,
                                    "Approved campaigns cannot be edited.");
                            return;
                        }

                        JsonObject json = parseJsonObject(exchange);

                        if (json.has("title")) {
                            campaign.setTitle(
                                    json.get("title").getAsString().trim()
                            );
                        }

                        if (json.has("description")) {
                            campaign.setDescription(
                                    json.get("description").getAsString().trim()
                            );
                        }

                        if (json.has("goal_amount")) {
                            campaign.setGoalAmount(
                                    json.get("goal_amount").getAsDouble()
                            );
                        }

                        if (campaign.getTitle().trim().isEmpty()
                                || campaign.getGoalAmount() <= 0
                                || !Double.isFinite(campaign.getGoalAmount())) {

                            sendError(exchange, 400,
                                    "Title and positive goal amount are required.");
                            return;
                        }

                        if (campaignDAO.updateCampaign(campaign)) {
                            sendJson(exchange, 200, campaignToMap(campaign));
                        } else {
                            sendError(exchange, 500, "Failed to update campaign.");
                        }

                    } else {
                        sendError(exchange, 404, "Campaign endpoint not found.");
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400, "Invalid campaign ID.");
                }

            } else if ("DELETE".equalsIgnoreCase(method)) {

                User user = getAuthenticatedUser(exchange);

                if (user == null) {
                    sendError(exchange, 401, "Please login first.");
                    return;
                }

                boolean isAdmin = "ADMIN".equalsIgnoreCase(user.getRole());
                boolean isCreator = "CREATOR".equalsIgnoreCase(user.getRole());

                if (!isAdmin && !isCreator) {
                    sendError(exchange, 403,
                            "You are not allowed to delete campaigns.");
                    return;
                }

                if (parts.length != 1) {
                    sendError(exchange, 400, "Campaign ID is required.");
                    return;
                }

                try {
                    int id = Integer.parseInt(parts[0]);
                    Campaign campaign = campaignDAO.getCampaignById(id);

                    if (campaign == null) {
                        sendError(exchange, 404, "Campaign not found.");
                        return;
                    }

                    if (isCreator && campaign.getCreatorId() != user.getUserId()) {
                        sendError(exchange, 403,
                                "You can only delete your own campaigns.");
                        return;
                    }

                    if (campaignDAO.deleteCampaign(id)) {
                        sendJson(
                                exchange,
                                200,
                                Collections.singletonMap("success", true)
                        );
                    } else {
                        sendError(exchange, 500, "Campaign deletion failed.");
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400, "Invalid campaign ID.");
                }

            } else {
                sendError(exchange, 405, "Method not allowed.");
            }
        }
    }

    static class ContributionHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            setCorsHeaders(exchange);

            String method = exchange.getRequestMethod();

            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            User user = getAuthenticatedUser(exchange);
            String path = exchange.getRequestURI().getPath();

            if ("GET".equalsIgnoreCase(method)) {
                Map<String, String> query = parseQueryParams(
                        exchange.getRequestURI().getQuery()
                );

                String campaignIdStr = query.get("campaign_id");
                String userIdStr = query.get("user_id");

                List<Contribution> list;

                if (campaignIdStr != null && !campaignIdStr.isEmpty()) {
                    try {
                        list = contributionDAO.getContributionsByCampaignId(
                                Integer.parseInt(campaignIdStr)
                        );
                    } catch (NumberFormatException e) {
                        sendError(exchange, 400, "Invalid campaign ID.");
                        return;
                    }

                } else if (userIdStr != null && !userIdStr.isEmpty()) {

                    if (user == null) {
                        sendError(exchange, 401, "Please login first.");
                        return;
                    }

                    try {
                        int requestedUserId = Integer.parseInt(userIdStr);

                        if (requestedUserId != user.getUserId()
                                && !"ADMIN".equalsIgnoreCase(user.getRole())) {

                            sendError(exchange, 403,
                                    "You can only view your own contributions.");
                            return;
                        }

                        list = contributionDAO.getContributionsByUserId(
                                requestedUserId
                        );

                    } catch (NumberFormatException e) {
                        sendError(exchange, 400, "Invalid user ID.");
                        return;
                    }

                } else {
                    if (user == null
                            || !"ADMIN".equalsIgnoreCase(user.getRole())) {

                        sendError(exchange, 403, "Admin access required.");
                        return;
                    }

                    list = contributionDAO.getAllContributions();
                }

                List<Map<String, Object>> result = new ArrayList<>();

                for (Contribution contribution : list) {
                    result.add(contributionToMap(contribution));
                }

                sendJson(exchange, 200, result);

            } else if ("POST".equalsIgnoreCase(method)) {

                if (user == null) {
                    sendError(exchange, 401, "Please login first.");
                    return;
                }

                if (!"CONTRIBUTOR".equalsIgnoreCase(user.getRole())) {
                    sendError(exchange, 403,
                            "Only contributors can make contributions.");
                    return;
                }

                JsonObject json = parseJsonObject(exchange);

                if (!json.has("campaign_id") || !json.has("amount")) {
                    sendError(exchange, 400,
                            "Campaign ID and amount are required.");
                    return;
                }

                try {
                    int campaignId = json.get("campaign_id").getAsInt();
                    double amount = json.get("amount").getAsDouble();

                    if (!Double.isFinite(amount) || amount <= 0) {
                        sendError(exchange, 400,
                                "Contribution must be a positive amount.");
                        return;
                    }

                    Campaign campaign = campaignDAO.getCampaignById(campaignId);

                    if (campaign == null) {
                        sendError(exchange, 404, "Campaign not found.");
                        return;
                    }

                    if (!"APPROVED".equalsIgnoreCase(campaign.getStatus())) {
                        sendError(exchange, 400,
                                "Contributions can only be made to approved campaigns.");
                        return;
                    }

                    Contribution contribution = new Contribution(
                            campaignId,
                            user.getUserId(),
                            amount
                    );

                    if (contributionDAO.addContribution(contribution)) {
                        createNotification(
                                campaign.getCreatorId(),
                                "New Contribution Received",
                                user.getName() + " contributed " + amount
                                        + " to your campaign '"
                                        + campaign.getTitle() + "'.",
                                "NEW_CONTRIBUTION",
                                campaignId
                        );

                        List<Contribution> mine =
                                contributionDAO.getContributionsByUserId(
                                        user.getUserId()
                                );

                        sendJson(
                                exchange,
                                201,
                                mine.isEmpty()
                                        ? contributionToMap(contribution)
                                        : contributionToMap(
                                                mine.get(mine.size() - 1)
                                        )
                        );

                    } else {
                        sendError(exchange, 500,
                                "Failed to record contribution.");
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400,
                            "Invalid campaign ID or amount.");
                }

            } else if ("DELETE".equalsIgnoreCase(method)) {

                if (user == null
                        || !"ADMIN".equalsIgnoreCase(user.getRole())) {

                    sendError(exchange, 403, "Admin access required.");
                    return;
                }

                String idStr = path.substring(
                        "/api/contributions".length()
                ).replace("/", "");

                try {
                    int id = Integer.parseInt(idStr);

                    if (contributionDAO.deleteContribution(id)) {
                        sendJson(
                                exchange,
                                200,
                                Collections.singletonMap("success", true)
                        );
                    } else {
                        sendError(exchange, 404, "Contribution not found.");
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400, "Invalid contribution ID.");
                }

            } else {
                sendError(exchange, 405, "Method not allowed.");
            }
        }
    }

    static class CampaignUpdateHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            setCorsHeaders(exchange);

            String method = exchange.getRequestMethod();

            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            if ("GET".equalsIgnoreCase(method)) {
                Map<String, String> query = parseQueryParams(
                        exchange.getRequestURI().getQuery()
                );

                String campaignId = query.get("campaign_id");
                List<CampaignUpdate> list;

                if (campaignId != null && !campaignId.isEmpty()) {
                    try {
                        list = updateDAO.getUpdatesByCampaign(
                                Integer.parseInt(campaignId)
                        );
                    } catch (NumberFormatException e) {
                        sendError(exchange, 400, "Invalid campaign ID.");
                        return;
                    }
                } else {
                    list = updateDAO.getAllUpdates();
                }

                List<Map<String, Object>> result = new ArrayList<>();

                for (CampaignUpdate update : list) {
                    Map<String, Object> map = new HashMap<>();

                    map.put("update_id", update.getUpdateId());
                    map.put("campaign_id", update.getCampaignId());
                    map.put("creator_id", update.getCreatorId());
                    map.put("title", update.getTitle());
                    map.put("message", update.getMessage());
                    map.put("update_date", update.getUpdateDate());

                    Campaign campaign = campaignDAO.getCampaignById(
                            update.getCampaignId()
                    );

                    map.put(
                            "campaign_title",
                            campaign == null
                                    ? "Campaign #" + update.getCampaignId()
                                    : campaign.getTitle()
                    );

                    result.add(map);
                }

                sendJson(exchange, 200, result);

            } else if ("POST".equalsIgnoreCase(method)) {
                User user = getAuthenticatedUser(exchange);

                if (user == null) {
                    sendError(exchange, 401, "Please login first.");
                    return;
                }

                if (!"CREATOR".equalsIgnoreCase(user.getRole())) {
                    sendError(exchange, 403, "Only creators can post updates.");
                    return;
                }

                JsonObject json = parseJsonObject(exchange);

                if (!json.has("campaign_id")
                        || !json.has("title")
                        || !json.has("message")) {

                    sendError(exchange, 400,
                            "Campaign ID, title and message are required.");
                    return;
                }

                try {
                    int campaignId = json.get("campaign_id").getAsInt();
                    Campaign campaign = campaignDAO.getCampaignById(campaignId);

                    if (campaign == null) {
                        sendError(exchange, 404, "Campaign not found.");
                        return;
                    }

                    if (campaign.getCreatorId() != user.getUserId()) {
                        sendError(exchange, 403,
                                "You can only post updates to your own campaigns.");
                        return;
                    }

                    String title = json.get("title").getAsString().trim();
                    String message = json.get("message").getAsString().trim();

                    if (title.isEmpty() || message.isEmpty()) {
                        sendError(exchange, 400,
                                "Title and message cannot be empty.");
                        return;
                    }

                    CampaignUpdate update = new CampaignUpdate(
                            campaignId,
                            user.getUserId(),
                            title,
                            message
                    );

                    if (updateDAO.addUpdate(update)) {
                        sendJson(exchange, 201, update);
                    } else {
                        sendError(exchange, 500, "Failed to create update.");
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400, "Invalid campaign ID.");
                }

            } else if ("DELETE".equalsIgnoreCase(method)) {
                User user = getAuthenticatedUser(exchange);

                if (user == null) {
                    sendError(exchange, 401, "Please login first.");
                    return;
                }

                if (!"CREATOR".equalsIgnoreCase(user.getRole())) {
                    sendError(exchange, 403,
                            "Only creators can delete updates.");
                    return;
                }

                String idStr = exchange.getRequestURI().getPath()
                        .substring("/api/updates".length())
                        .replace("/", "");

                try {
                    int id = Integer.parseInt(idStr);
                    CampaignUpdate update = updateDAO.getUpdateById(id);

                    if (update == null) {
                        sendError(exchange, 404, "Update not found.");
                        return;
                    }

                    if (update.getCreatorId() != user.getUserId()) {
                        sendError(exchange, 403,
                                "You can only delete your own updates.");
                        return;
                    }

                    if (updateDAO.deleteUpdate(id)) {
                        sendJson(
                                exchange,
                                200,
                                Collections.singletonMap("success", true)
                        );
                    } else {
                        sendError(exchange, 500, "Failed to delete update.");
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400, "Invalid update ID.");
                }

            } else {
                sendError(exchange, 405, "Method not allowed.");
            }
        }
    }

    static class UserHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            setCorsHeaders(exchange);

            String method = exchange.getRequestMethod();

            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            String idStr = exchange.getRequestURI().getPath()
                    .substring("/api/users".length())
                    .replace("/", "");

            User user = getAuthenticatedUser(exchange);

            if ("GET".equalsIgnoreCase(method)) {

                if (idStr.isEmpty()) {
                    if (user == null
                            || !"ADMIN".equalsIgnoreCase(user.getRole())) {

                        sendError(exchange, 403, "Admin access required.");
                        return;
                    }

                    List<Map<String, Object>> result = new ArrayList<>();

                    for (User currentUser : userDAO.getAllUsers()) {
                        result.add(userToMap(currentUser));
                    }

                    sendJson(exchange, 200, result);

                } else {
                    try {
                        int id = Integer.parseInt(idStr);

                        if (user == null
                                || (user.getUserId() != id
                                && !"ADMIN".equalsIgnoreCase(user.getRole()))) {

                            sendError(exchange, 403,
                                    "You can only view your own profile.");
                            return;
                        }

                        User target = userDAO.getUserById(id);

                        if (target == null) {
                            sendError(exchange, 404, "User not found.");
                        } else {
                            sendJson(exchange, 200, userToMap(target));
                        }

                    } catch (NumberFormatException e) {
                        sendError(exchange, 400, "Invalid user ID.");
                    }
                }

            } else if ("PUT".equalsIgnoreCase(method)) {

                if (user == null) {
                    sendError(exchange, 401, "Please login first.");
                    return;
                }

                try {
                    int id = Integer.parseInt(idStr);

                    if (id != user.getUserId()
                            && !"ADMIN".equalsIgnoreCase(user.getRole())) {

                        sendError(exchange, 403,
                                "You can only update your own profile.");
                        return;
                    }

                    User target = userDAO.getUserById(id);

                    if (target == null) {
                        sendError(exchange, 404, "User not found.");
                        return;
                    }

                    JsonObject json = parseJsonObject(exchange);

                    if (json.has("name")) {
                        target.setName(
                                json.get("name").getAsString().trim()
                        );
                    }

                    if (json.has("email")) {
                        target.setEmail(
                                json.get("email").getAsString()
                                        .trim().toLowerCase()
                        );
                    }

                    if (json.has("password")
                            && !json.get("password").getAsString()
                                    .trim().isEmpty()) {

                        target.setPassword(
                                json.get("password").getAsString()
                        );
                    }

                    if (userDAO.updateuser(target)) {
                        sendJson(
                                exchange,
                                200,
                                userToMap(userDAO.getUserById(id))
                        );
                    } else {
                        sendError(exchange, 500, "Failed to update profile.");
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400, "Invalid user ID.");
                }

            } else if ("DELETE".equalsIgnoreCase(method)) {

                if (user == null
                        || !"ADMIN".equalsIgnoreCase(user.getRole())) {

                    sendError(exchange, 403, "Admin access required.");
                    return;
                }

                try {
                    int id = Integer.parseInt(idStr);

                    if (userDAO.deleteUser(id)) {
                        sendJson(
                                exchange,
                                200,
                                Collections.singletonMap("success", true)
                        );
                    } else {
                        sendError(exchange, 404, "User not found.");
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400, "Invalid user ID.");
                }

            } else {
                sendError(exchange, 405, "Method not allowed.");
            }
        }
    }

    static class SavedCauseHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            setCorsHeaders(exchange);

            String method = exchange.getRequestMethod();

            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            User user = getAuthenticatedUser(exchange);

            if (user == null) {
                sendError(exchange, 401, "Please login first.");
                return;
            }

            String path = exchange.getRequestURI().getPath()
                    .substring("/api/saved-causes".length());

            if (path.startsWith("/")) {
                path = path.substring(1);
            }

            if ("GET".equalsIgnoreCase(method)) {

                if (!path.isEmpty()) {
                    sendError(exchange, 404, "Saved causes endpoint not found.");
                    return;
                }

                sendJson(exchange, 200,
                        savedCauseDAO.getSavedCauseIds(user.getUserId()));

            } else if ("POST".equalsIgnoreCase(method)
                    || "DELETE".equalsIgnoreCase(method)) {

                if (path.isEmpty() || path.contains("/")) {
                    sendError(exchange, 400, "Campaign ID is required.");
                    return;
                }

                try {
                    int campaignId = Integer.parseInt(path);

                    if (campaignId <= 0) {
                        sendError(exchange, 400, "Invalid campaign ID.");
                        return;
                    }

                    Campaign campaign = campaignDAO.getCampaignById(campaignId);

                    if (campaign == null) {
                        sendError(exchange, 404, "Campaign not found.");
                        return;
                    }

                    if ("POST".equalsIgnoreCase(method)) {

                        if (savedCauseDAO.getSavedCauseIds(user.getUserId())
                                .contains(campaignId)) {
                            sendJson(exchange, 200,
                                    Collections.singletonMap("success", true));
                            return;
                        }

                        if (savedCauseDAO.saveCause(user.getUserId(), campaignId)) {
                            sendJson(exchange, 200,
                                    Collections.singletonMap("success", true));
                        } else {
                            sendError(exchange, 500, "Failed to save cause.");
                        }

                    } else {

                        if (savedCauseDAO.removeSavedCause(
                                user.getUserId(), campaignId)) {
                            sendJson(exchange, 200,
                                    Collections.singletonMap("success", true));
                        } else {
                            sendError(exchange, 404, "Saved cause not found.");
                        }
                    }

                } catch (NumberFormatException e) {
                    sendError(exchange, 400, "Invalid campaign ID.");
                }

            } else {
                sendError(exchange, 405, "Method not allowed.");
            }
        }
    }

    static class NotificationHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            setCorsHeaders(exchange);

            String method = exchange.getRequestMethod();

            if ("OPTIONS".equalsIgnoreCase(method)) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            User user = getAuthenticatedUser(exchange);

            if (user == null) {
                sendError(exchange, 401, "Please login first.");
                return;
            }

            String path = exchange.getRequestURI().getPath()
                    .substring("/api/notifications".length());

            if (path.startsWith("/")) {
                path = path.substring(1);
            }

            if ("GET".equalsIgnoreCase(method)) {

                if (!path.isEmpty()) {
                    sendError(exchange, 404,
                            "Notification endpoint not found.");
                    return;
                }

                String sql = "SELECT notification_id, title, message, "
                        + "notification_type, related_campaign_id, is_read, created_at "
                        + "FROM notifications WHERE user_id = ? "
                        + "ORDER BY created_at DESC";

                try (Connection connection = DBConnection.getConnection()) {

                    if (connection == null) {
                        sendError(exchange, 500,
                                "Database connection failed.");
                        return;
                    }

                    List<Map<String, Object>> notifications = new ArrayList<>();

                    try (PreparedStatement statement =
                                 connection.prepareStatement(sql)) {

                        statement.setInt(1, user.getUserId());

                        try (ResultSet result = statement.executeQuery()) {
                            while (result.next()) {
                                Map<String, Object> notification =
                                        new LinkedHashMap<>();

                                notification.put(
                                        "notification_id",
                                        result.getInt("notification_id")
                                );

                                notification.put(
                                        "title",
                                        result.getString("title")
                                );

                                notification.put(
                                        "message",
                                        result.getString("message")
                                );

                                notification.put(
                                        "notification_type",
                                        result.getString("notification_type")
                                );

                                notification.put(
                                        "related_campaign_id",
                                        result.getObject("related_campaign_id")
                                );

                                notification.put(
                                        "is_read",
                                        result.getBoolean("is_read")
                                );

                                notification.put(
                                        "created_at",
                                        result.getTimestamp("created_at").toString()
                                );

                                notifications.add(notification);
                            }
                        }
                    }

                    sendJson(exchange, 200, notifications);

                } catch (SQLException e) {
                    e.printStackTrace();
                    sendError(exchange, 500,
                            "Failed to load notifications.");
                }

            } else if ("PUT".equalsIgnoreCase(method)) {

                String sql;

                if ("read-all".equalsIgnoreCase(path)) {
                    sql = "UPDATE notifications SET is_read = TRUE WHERE user_id = ?";

                    try (Connection connection = DBConnection.getConnection()) {

                        if (connection == null) {
                            sendError(exchange, 500,
                                    "Database connection failed.");
                            return;
                        }

                        try (PreparedStatement statement =
                                     connection.prepareStatement(sql)) {

                            statement.setInt(1, user.getUserId());
                            statement.executeUpdate();

                            sendJson(
                                    exchange,
                                    200,
                                    Collections.singletonMap("success", true)
                            );
                        }

                    } catch (SQLException e) {
                        e.printStackTrace();
                        sendError(exchange, 500,
                                "Failed to mark notifications as read.");
                    }

                } else {
                    String[] parts = path.split("/");

                    if (parts.length != 2
                            || !"read".equalsIgnoreCase(parts[1])) {

                        sendError(exchange, 404,
                                "Notification endpoint not found.");
                        return;
                    }

                    try {
                        int notificationId = Integer.parseInt(parts[0]);

                        sql = "UPDATE notifications SET is_read = TRUE "
                                + "WHERE notification_id = ? AND user_id = ?";

                        try (Connection connection = DBConnection.getConnection()) {

                            if (connection == null) {
                                sendError(exchange, 500,
                                        "Database connection failed.");
                                return;
                            }

                            try (PreparedStatement statement =
                                         connection.prepareStatement(sql)) {

                                statement.setInt(1, notificationId);
                                statement.setInt(2, user.getUserId());

                                int updated = statement.executeUpdate();

                                if (updated > 0) {
                                    sendJson(
                                            exchange,
                                            200,
                                            Collections.singletonMap("success", true)
                                    );
                                } else {
                                    sendError(exchange, 404,
                                            "Notification not found.");
                                }
                            }
                        }

                    } catch (NumberFormatException e) {
                        sendError(exchange, 400,
                                "Invalid notification ID.");
                    } catch (SQLException e) {
                        e.printStackTrace();
                        sendError(exchange, 500,
                                "Failed to update notification.");
                    }
                }

            } else {
                sendError(exchange, 405, "Method not allowed.");
            }
        }
    }

    static class StatsHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            setCorsHeaders(exchange);

            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }

            List<Campaign> campaigns = campaignDAO.getAllCampaigns();
            List<Contribution> contributions =
                    contributionDAO.getAllContributions();
            List<User> users = userDAO.getAllUsers();

            double totalRaised = 0.0;
            int active = 0;
            int pending = 0;

            for (Campaign campaign : campaigns) {
                totalRaised += campaign.getRaisedAmount();

                if ("APPROVED".equalsIgnoreCase(campaign.getStatus())) {
                    active++;
                } else if ("PENDING".equalsIgnoreCase(campaign.getStatus())) {
                    pending++;
                }
            }

            Map<String, Object> stats = new HashMap<>();

            stats.put("totalRaised", totalRaised);
            stats.put("totalCampaigns", campaigns.size());
            stats.put("activeCampaigns", active);
            stats.put("pendingCampaigns", pending);
            stats.put("contributionsCount", contributions.size());
            stats.put("usersCount", users.size());

            sendJson(exchange, 200, stats);
        }
    }

    static class StaticFileHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();

            if (path == null || path.equals("/")) {
                path = "/index.html";
            }

            File webRoot = new File(
                    System.getProperty("user.dir"),
                    "Frontend"
            ).getCanonicalFile();

            File target = new File(
                    webRoot,
                    path.substring(1)
            ).getCanonicalFile();

            if (!target.toPath().startsWith(webRoot.toPath())
                    || !target.exists()
                    || target.isDirectory()) {

                exchange.sendResponseHeaders(404, -1);
                return;
            }

            String name = target.getName().toLowerCase();
            String type = "text/plain; charset=UTF-8";

            if (name.endsWith(".html")) {
                type = "text/html; charset=UTF-8";
            } else if (name.endsWith(".css")) {
                type = "text/css; charset=UTF-8";
            } else if (name.endsWith(".js")) {
                type = "application/javascript; charset=UTF-8";
            } else if (name.endsWith(".png")) {
                type = "image/png";
            } else if (name.endsWith(".jpg") || name.endsWith(".jpeg")) {
                type = "image/jpeg";
            } else if (name.endsWith(".svg")) {
                type = "image/svg+xml";
            } else if (name.endsWith(".json")) {
                type = "application/json; charset=UTF-8";
            }

            byte[] bytes = Files.readAllBytes(target.toPath());

            exchange.getResponseHeaders().set("Content-Type", type);
            setCorsHeaders(exchange);
            exchange.sendResponseHeaders(200, bytes.length);

            try (OutputStream output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        }
    }

    private static Map<String, Object> userToMap(User user) {
        Map<String, Object> map = new HashMap<>();

        map.put("user_id", user.getUserId());
        map.put("name", user.getName());
        map.put("email", user.getEmail());
        map.put(
                "role",
                user.getRole() != null
                        ? user.getRole().toLowerCase()
                        : "contributor"
        );

        return map;
    }

    private static Map<String, Object> campaignToMap(Campaign campaign) {
        Map<String, Object> map = new HashMap<>();

        map.put("campaign_id", campaign.getCampaignId());
        map.put("creator_id", campaign.getCreatorId());
        map.put("title", campaign.getTitle());
        map.put("description", campaign.getDescription());
        map.put("goal_amount", campaign.getGoalAmount());
        map.put("raised_amount", campaign.getRaisedAmount());
        map.put("status", campaign.getStatus());

        String text = (
                campaign.getTitle() + " " + campaign.getDescription()
        ).toLowerCase();

        String category = "Community";

        if (text.contains("education")
                || text.contains("school")
                || text.contains("book")
                || text.contains("student")) {

            category = "Education";

        } else if (text.contains("medical")
                || text.contains("health")
                || text.contains("surgery")
                || text.contains("hospital")) {

            category = "Medical";

        } else if (text.contains("flood")
                || text.contains("relief")
                || text.contains("emergency")
                || text.contains("disaster")) {

            category = "Emergency";

        } else if (text.contains("animal")
                || text.contains("dog")
                || text.contains("shelter")
                || text.contains("cat")) {

            category = "Other";

        } else if (text.contains("water")
                || text.contains("clean")
                || text.contains("green")
                || text.contains("solar")) {

            category = "Environment";
        }

        map.put("category", category);

        User creator = userDAO.getUserById(campaign.getCreatorId());

        if (creator != null) {
            map.put("creator_name", creator.getName());
        } else {
            map.put("creator_name", "Creator #" + campaign.getCreatorId());
        }

        return map;
    }

    private static Map<String, Object> contributionToMap(
            Contribution contribution) {

        Map<String, Object> map = new HashMap<>();

        map.put("contribution_id", contribution.getContributionId());
        map.put("campaign_id", contribution.getCampaignId());
        map.put("user_id", contribution.getUserId());
        map.put("amount", contribution.getAmount());
        map.put("contribution_date", contribution.getContributionDate());

        Campaign campaign = campaignDAO.getCampaignById(
                contribution.getCampaignId()
        );

        map.put(
                "campaign_title",
                campaign != null
                        ? campaign.getTitle()
                        : "Campaign #" + contribution.getCampaignId()
        );

        User user = userDAO.getUserById(contribution.getUserId());

        map.put(
                "contributor_name",
                user != null ? user.getName() : "Anonymous Contributor"
        );

        return map;
    }

    private static void createNotification(
            int userId,
            String title,
            String message,
            String type,
            Integer campaignId) {

        String sql = "INSERT INTO notifications "
                + "(user_id, title, message, notification_type, related_campaign_id) "
                + "VALUES (?, ?, ?, ?, ?)";

        try (Connection connection = DBConnection.getConnection()) {

            if (connection == null) {
                System.out.println("Notification database connection failed.");
                return;
            }

            try (PreparedStatement statement =
                         connection.prepareStatement(sql)) {

                statement.setInt(1, userId);
                statement.setString(2, title);
                statement.setString(3, message);
                statement.setString(4, type);

                if (campaignId == null) {
                    statement.setNull(5, java.sql.Types.INTEGER);
                } else {
                    statement.setInt(5, campaignId);
                }

                statement.executeUpdate();
            }

        } catch (SQLException e) {
            System.out.println("Failed to create notification.");
            e.printStackTrace();
        }
    }
}
