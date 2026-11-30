
package dao;

import database.DBConnection;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class SavedCauseDAO {

    public boolean saveCause(int userId, int campaignId) {
        String sql = "INSERT IGNORE INTO saved_causes (user_id, campaign_id) VALUES (?, ?)";

        try (Connection con = DBConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {

            ps.setInt(1, userId);
            ps.setInt(2, campaignId);

            return ps.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    public boolean removeSavedCause(int userId, int campaignId) {
        String sql = "DELETE FROM saved_causes WHERE user_id = ? AND campaign_id = ?";

        try (Connection con = DBConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {

            ps.setInt(1, userId);
            ps.setInt(2, campaignId);

            return ps.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    public List<Integer> getSavedCauseIds(int userId) {
        List<Integer> ids = new ArrayList<>();
        String sql = "SELECT campaign_id FROM saved_causes WHERE user_id = ?";

        try (Connection con = DBConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {

            ps.setInt(1, userId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getInt("campaign_id"));
                }
            }

        } catch (SQLException e) {
            e.printStackTrace();
        }

        return ids;
    }
}
