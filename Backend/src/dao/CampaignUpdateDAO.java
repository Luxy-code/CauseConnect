
package dao;

import database.DBConnection;
import model.CampaignUpdate;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class CampaignUpdateDAO {

    public boolean addUpdate(CampaignUpdate update) {
        String sql = "INSERT INTO campaign_updates (campaign_id, creator_id, title, message) VALUES (?, ?, ?, ?)";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setInt(1, update.getCampaignId());
            statement.setInt(2, update.getCreatorId());
            statement.setString(3, update.getTitle());
            statement.setString(4, update.getMessage());

            return statement.executeUpdate() > 0;

        } catch (SQLException e) {
            System.out.println("Failed to add campaign update.");
            e.printStackTrace();
            return false;
        }
    }

    public List<CampaignUpdate> getUpdatesByCampaign(int campaignId) {
        List<CampaignUpdate> updates = new ArrayList<>();
        String sql = "SELECT * FROM campaign_updates WHERE campaign_id = ? ORDER BY update_date DESC";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setInt(1, campaignId);
            ResultSet resultSet = statement.executeQuery();

            while (resultSet.next()) {
                CampaignUpdate update = new CampaignUpdate(
                        resultSet.getInt("update_id"),
                        resultSet.getInt("campaign_id"),
                        resultSet.getInt("creator_id"),
                        resultSet.getString("title"),
                        resultSet.getString("message"),
                        resultSet.getString("update_date")
                );

                updates.add(update);
            }

        } catch (SQLException e) {
            System.out.println("Failed to get campaign updates.");
            e.printStackTrace();
        }

        return updates;
    }

    public List<CampaignUpdate> getAllUpdates() {
        List<CampaignUpdate> updates = new ArrayList<>();
        String sql = "SELECT * FROM campaign_updates ORDER BY update_date DESC";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet resultSet = statement.executeQuery()) {

            while (resultSet.next()) {
                CampaignUpdate update = new CampaignUpdate(
                        resultSet.getInt("update_id"),
                        resultSet.getInt("campaign_id"),
                        resultSet.getInt("creator_id"),
                        resultSet.getString("title"),
                        resultSet.getString("message"),
                        resultSet.getString("update_date")
                );

                updates.add(update);
            }

        } catch (SQLException e) {
            System.out.println("Failed to get all campaign updates.");
            e.printStackTrace();
        }

        return updates;
    }

    public boolean deleteUpdate(int updateId) {
        String sql = "DELETE FROM campaign_updates WHERE update_id = ?";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setInt(1, updateId);

            return statement.executeUpdate() > 0;

        } catch (SQLException e) {
            System.out.println("Failed to delete campaign update.");
            e.printStackTrace();
            return false;
        }
    }

    public CampaignUpdate getUpdateById(int updateId) {
        String sql = "SELECT * FROM campaign_updates WHERE update_id = ?";

        try (Connection connection = DBConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {

            statement.setInt(1, updateId);
            ResultSet resultSet = statement.executeQuery();

            if (resultSet.next()) {
                return new CampaignUpdate(
                        resultSet.getInt("update_id"),
                        resultSet.getInt("campaign_id"),
                        resultSet.getInt("creator_id"),
                        resultSet.getString("title"),
                        resultSet.getString("message"),
                        resultSet.getString("update_date")
                );
            }

        } catch (SQLException e) {
            System.out.println("Failed to get campaign update.");
            e.printStackTrace();
        }

        return null;
    }
}
