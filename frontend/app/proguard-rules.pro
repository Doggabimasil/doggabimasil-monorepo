# 도깨비마실 출시 빌드(R8) 규칙.
# 앱 코드는 리플렉션·직렬화 라이브러리를 쓰지 않는다(JSON은 org.json으로 직접 읽는다).
# Firebase·네이버 지도·Credentials·AndroidX는 라이브러리에 들어 있는 규칙을 그대로 쓴다.
# 레이아웃에서 쓰는 커스텀 뷰와 매니페스트의 화면은 빌드 도구가 자동으로 남긴다.

# 오류 보고의 스택을 읽을 수 있게 줄 번호는 남긴다.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
