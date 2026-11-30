
package service;

import dao.UserDAO;
import model.User;

import java.util.Scanner;

public class Login {

    public static User loginUser(Scanner sc) {
        UserDAO userDAO = new UserDAO();

        System.out.println("\n--- Login ---");

        System.out.print("Enter email: ");
        String email = sc.nextLine();

        System.out.print("Enter password: ");
        String password = sc.nextLine();

        User user = userDAO.login(email, password);

        if (user != null) {
            System.out.println("\nLogin successful!");
            System.out.println("Welcome, " + user.getName());
            return user;
        }

        System.out.println("\nInvalid email or password.");
        return null;
    }
}
