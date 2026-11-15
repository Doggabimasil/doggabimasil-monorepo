package kr.doggabi.server.member;

import jakarta.servlet.http.HttpServletRequest;
import kr.doggabi.server.auth.AuthErrors;
import kr.doggabi.server.auth.CurrentMember;
import kr.doggabi.server.common.ApiException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;

@RestController
@RequestMapping("/api/v1/members/me/profile")
class MemberProfileController {
    private static final int MAX_IMAGE_BYTES = 262144;
    private static final int MAX_BODY_BYTES = ((MAX_IMAGE_BYTES + 2) / 3) * 4 + 512;
    private final MemberRepository members;
    private final JsonMapper json;

    MemberProfileController(MemberRepository members, JsonMapper json) {
        this.members = members;
        this.json = json;
    }

    record Profile(String nickname, String imageBase64) {}

    @GetMapping
    ResponseEntity<Profile> profile(@CurrentMember Member member) {
        return response(members.profile(member.uid()).orElseThrow(AuthErrors::accountDeleting));
    }

    @PutMapping(consumes = "application/json")
    ResponseEntity<Profile> update(@CurrentMember Member member, HttpServletRequest request) throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) throw invalid();
        Profile update;
        try {
            var fields = json.readTree(body);
            if (fields == null || !fields.isObject() || !fields.has("nickname") || !fields.has("imageBase64")) {
                throw invalid();
            }
            update = json.treeToValue(fields, Profile.class);
        } catch (tools.jackson.core.JacksonException malformed) {
            throw invalid();
        }
        String nickname = update == null || update.nickname() == null ? "" : update.nickname().strip();
        if (nickname.isEmpty() || nickname.codePointCount(0, nickname.length()) > MemberService.NICKNAME_MAX
                || nickname.codePoints().anyMatch(Character::isISOControl)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MEMBER_NICKNAME_INVALID", "닉네임은 1~12자로 입력해 주세요.");
        }

        byte[] image = image(update.imageBase64());
        if (!members.updateProfile(member.uid(), nickname, image)) throw AuthErrors.accountDeleting();
        return response(new Profile(nickname, image == null ? null : Base64.getEncoder().encodeToString(image)));
    }

    private static ResponseEntity<Profile> response(Profile profile) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profile);
    }

    private static byte[] image(String encoded) {
        if (encoded == null) return null;
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            if (bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) throw invalid();
            try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) throw invalid();
                var reader = readers.next();
                try {
                    reader.setInput(stream, true, true);
                    if (!"JPEG".equalsIgnoreCase(reader.getFormatName())
                            || reader.getWidth(0) > 512 || reader.getHeight(0) > 512) throw invalid();
                    var pixels = reader.read(0);
                    var normalized = new java.io.ByteArrayOutputStream();
                    ImageIO.write(pixels, "JPEG", normalized);
                    if (normalized.size() == 0 || normalized.size() > MAX_IMAGE_BYTES) throw invalid();
                    return normalized.toByteArray();
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException | IllegalArgumentException malformed) {
            throw invalid();
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "REQUEST_INVALID", "프로필 사진을 확인해 주세요.");
    }
}
