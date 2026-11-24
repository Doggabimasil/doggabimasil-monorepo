# 도깨비마실 출시 빌드(R8) 규칙.
# 앱 코드는 리플렉션·직렬화 라이브러리를 쓰지 않는다(JSON은 org.json으로 직접 읽는다).
# Firebase·네이버 지도·Credentials·AndroidX는 라이브러리에 들어 있는 규칙을 그대로 쓴다.
# 레이아웃에서 쓰는 커스텀 뷰와 매니페스트의 화면은 빌드 도구가 자동으로 남긴다.

# 오류 보고의 스택을 읽을 수 있게 줄 번호는 남긴다.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 프래그먼트는 상태 복원 때 이름으로 다시 만들어지므로 기본 생성자를 남긴다(androidx.fragment 기본 규칙과 같음).
# 단, Material 라이브러리의 프래그먼트(날짜·시간 선택기, 시트 프래그먼트)는 앱이 쓰지 않으므로 남기지 않는다. 그 안에 Android 15에서 지원 중단된
# Window.setStatusBarColor·setNavigationBarColor 호출이 있어 Google Play가 경고하기 때문이다.
-keepclasseswithmembers,allowobfuscation public class !com.google.android.material.**,** extends androidx.fragment.app.Fragment {
    public <init>();
}
