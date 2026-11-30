
package dao;

import database.DBConnection;
import model.User;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.security.spec.KeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class UserDAO {

    private static final int ITERATIONS = 210000;
    private static final int SALT_LENGTH = 16;
    private static final int KEY_LENGTH = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    // Generate a secure password hash.
    private String hashPassword(String password) throws Exception {
        byte[] salt = new byte[SALT_LENGTH];
        RANDOM.nextBytes(salt);

        KeySpec spec = new PBEKeySpec(
                password.toCharArray(),
                salt,
                ITERATIONS,
                KEY_LENGTH
        );

        SecretKeyFactory factory =
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");

        byte[] hash = factory.generateSecret(spec).getEncoded();

        return "PBKDF2$" + ITERATIONS + "$"
                + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(hash);
    }

    // Verify a password against its stored hash.
    private boolean verifyPassword(String password, String stored)
            throws Exception {

        String[] parts = stored.split("\\$");

        if (parts.length != 4 || !parts[0].equals("PBKDF2")) {
            return false;
        }

        int iterations = Integer.parseInt(parts[1]);

        if (iterations < 100000 || iterations > 1000000) {
            return false;
        }

        byte[] salt = Base64.getDecoder().decode(parts[2]);
        byte[] expectedHash = Base64.getDecoder().decode(parts[3]);

        KeySpec spec = new PBEKeySpec(
                password.toCharArray(),
                salt,
                iterations,
                expectedHash.length * 8
        );

        SecretKeyFactory factory =
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");

        byte[] actualHash = factory.generateSecret(spec).getEncoded();

        return MessageDigest.isEqual(expectedHash, actualHash);
    }

    // Check whether a password is already hashed.
    private boolean isHashed(String password) {
        return password != null && password.startsWith("PBKDF2$");
    }

    // Login with automatic migration of old plain-text passwords.
    public User login(String email, String password) {
        String sql = "SELECT * FROM users WHERE email = ?";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setString(1, email);

            try (ResultSet result = statement.executeQuery()) {

                if (!result.next()) {
                    return null;
                }

                String storedPassword = result.getString("password");
                boolean valid;

                if (isHashed(storedPassword)) {
                    valid = verifyPassword(password, storedPassword);
                } else {
                    // Support existing plain-text accounts temporarily.
                    valid = MessageDigest.isEqual(
                            password.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                            storedPassword.getBytes(java.nio.charset.StandardCharsets.UTF_8)
                    );

                    // Upgrade old password after successful login.
                    if (valid) {
                        String newHash = hashPassword(password);

                        String updateSQL =
                                "UPDATE users SET password = ? WHERE user_id = ? AND password = ?";

                        try (PreparedStatement update =
                                     connection.prepareStatement(updateSQL)) {

                            update.setString(1, newHash);
                            update.setInt(2, result.getInt("user_id"));
                            update.setString(3, storedPassword);
                            update.executeUpdate();
                        }
                    }
                }

                if (!valid) {
                    return null;
                }

                return new User(
                        result.getInt("user_id"),
                        result.getString("name"),
                        result.getString("email"),
                        storedPassword,
                        result.getString("role")
                );
            }

        } catch (Exception e) {
            System.out.println("Login failed.");
            e.printStackTrace();
        }

        return null;
    }

    public boolean updateuser(User user) {
        boolean changePassword =
                user.getPassword() != null && !user.getPassword().isEmpty();

        String sql = changePassword
                ? "UPDATE users SET name = ?, email = ?, password = ? WHERE user_id = ?"
                : "UPDATE users SET name = ?, email = ? WHERE user_id = ?";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setString(1, user.getName());
            statement.setString(2, user.getEmail());

            if (changePassword) {
                statement.setString(3, hashPassword(user.getPassword()));
                statement.setInt(4, user.getUserId());
            } else {
                statement.setInt(3, user.getUserId());
            }

            return statement.executeUpdate() > 0;

        } catch (Exception e) {
            System.out.println("Profile update failed.");
            e.printStackTrace();
            return false;
        }
    }

    public boolean register(User user) {
        String sql =
                "INSERT INTO users (name, email, password, role) VALUES (?, ?, ?, ?)";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     sql, Statement.RETURN_GENERATED_KEYS)) {

            if (user.getPassword() == null || user.getPassword().isEmpty()) {
                return false;
            }

            statement.setString(1, user.getName());
            statement.setString(2, user.getEmail());
            statement.setString(3, hashPassword(user.getPassword()));
            statement.setString(4, user.getRole() != null
                    ? user.getRole().toUpperCase()
                    : "CONTRIBUTOR");

            return statement.executeUpdate() > 0;

        } catch (Exception e) {
            System.out.println("Registration failed: " + e.getMessage());
            e.printStackTrace();
            return false;
        }
    }

    public User getUserById(int userId) {
        String sql = "SELECT * FROM users WHERE user_id = ?";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setInt(1, userId);

            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return new User(
                            result.getInt("user_id"),
                            result.getString("name"),
                            result.getString("email"),
                            result.getString("password"),
                            result.getString("role")
                    );
                }
            }

        } catch (SQLException e) {
            System.out.println("Failed to fetch user by id.");
            e.printStackTrace();
        }

        return null;
    }

    public User getUserByEmail(String email) {
        String sql = "SELECT * FROM users WHERE email = ?";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setString(1, email);

            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return new User(
                            result.getInt("user_id"),
                            result.getString("name"),
                            result.getString("email"),
                            result.getString("password"),
                            result.getString("role")
                    );
                }
            }

        } catch (SQLException e) {
            System.out.println("Failed to fetch user by email.");
            e.printStackTrace();
        }

        return null;
    }

    public List<User> getAllUsers() {
        List<User> users = new ArrayList<>();
        String sql = "SELECT * FROM users";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {

            while (result.next()) {
                users.add(new User(
                        result.getInt("user_id"),
                        result.getString("name"),
                        result.getString("email"),
                        result.getString("password"),
                        result.getString("role")
                ));
            }

        } catch (SQLException e) {
            System.out.println("Failed to fetch all users.");
            e.printStackTrace();
        }

        return users;
    }

    public boolean deleteUser(int userId) {
        String sql = "DELETE FROM users WHERE user_id = ?";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setInt(1, userId);

            return statement.executeUpdate() > 0;

        } catch (SQLException e) {
            System.out.println("Failed to delete user.");
            e.printStackTrace();
            return false;
        }
    }
}
