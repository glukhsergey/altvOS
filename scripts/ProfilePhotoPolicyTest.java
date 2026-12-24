package com.altvos;

public final class ProfilePhotoPolicyTest {
    public static void main(String[] args) {
        assert ProfilePhotoPolicy.acceptSelection(true, "com.google", "user@example.com");
        assert !ProfilePhotoPolicy.acceptSelection(false, "com.google", "user@example.com");
        assert !ProfilePhotoPolicy.acceptSelection(true, "other", "user@example.com");
        assert !ProfilePhotoPolicy.acceptSelection(true, "com.google", null);
        assert !ProfilePhotoPolicy.acceptSelection(true, "com.google", "");
        assert ProfilePhotoPolicy.picture(null) == null;
        assert ProfilePhotoPolicy.picture("{}") == null;
        assert ProfilePhotoPolicy.picture("{\"picture\":\"https://lh3.googleusercontent.com/a/photo\"}")
                .equals("https://lh3.googleusercontent.com/a/photo=s192-c");
        assert ProfilePhotoPolicy.picture("{\"picture\":\"https://lh3.googleusercontent.com/a/photo=s96-c\"}")
                .equals("https://lh3.googleusercontent.com/a/photo=s192-c");
        assert ProfilePhotoPolicy.picture("{\"name\":\"A\",\"picture\":\"http://lh3.googleusercontent.com/a/x=s64-c\"}")
                .equals("https://lh3.googleusercontent.com/a/x=s192-c");
        assert ProfilePhotoPolicy.picture("{\"picture\":\"https:\\/\\/lh3.googleusercontent.com\\/a\\/y=s96-c\"}")
                .equals("https://lh3.googleusercontent.com/a/y=s192-c");
        assert ProfilePhotoPolicy.sized("https://example.com/a.png").equals("https://example.com/a.png");
        System.out.println("Profile photo policy tests passed");
    }
}
