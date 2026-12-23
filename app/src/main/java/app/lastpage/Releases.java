package app.lastpage;
import java.net.URI;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
final class Releases {
  static final class Pick {
    final int version;
    final String displayVersion, apkUrl, digest, pageUrl;
    Pick(int v, String display, String u, String d, String p) {
      version=v; displayVersion=display; apkUrl=u; digest=d; pageUrl=p;
    }
  }
  static boolean validSha256(String digest) {
    return digest != null && digest.matches("(?i)sha256:[0-9a-f]{64}");
  }

  private static boolean trustedAssetUrl(String url, String tag, String assetName) {
    try {
      URI uri = new URI(url);
      String expectedPath = "/JoyfulAs/LastPage/releases/download/" + tag + "/" + assetName;
      return "https".equalsIgnoreCase(uri.getScheme())
          && "github.com".equalsIgnoreCase(uri.getHost())
          && uri.getPort() == -1 && uri.getUserInfo() == null
          && uri.getQuery() == null && uri.getFragment() == null
          && expectedPath.equals(uri.getPath());
    } catch (Exception ignored) {
      return false;
    }
  }

  static Pick pick(String json,long installed)throws JSONException{return pick(json,installed,false);}
  static Pick pick(String json,long installed,boolean guardfix)throws JSONException{
    JSONArray releases=new JSONArray(json); Pick best=null;
    for(int i=0;i<releases.length();i++){
      JSONObject r=releases.getJSONObject(i);
      if(r.optBoolean("draft")||r.optBoolean("prerelease"))continue;
      String prefix=guardfix?"guardfix-":"lite-",tag=r.optString("tag_name","");
      if(!tag.startsWith(prefix))continue;
      String number=tag.substring(prefix.length());
      if(!number.matches("[0-9]+"))continue;
      int version;
      try{version=Integer.parseInt(number);}catch(NumberFormatException e){continue;}
      if(version<=installed||(best!=null&&version<=best.version))continue;
      JSONArray assets=r.optJSONArray("assets");
      for(int j=0;assets!=null&&j<assets.length();j++){
        JSONObject a=assets.getJSONObject(j);
        String name=a.optString("name","");
        String display;
        if(guardfix){
          if(!name.matches("LastPageLite-v0\\.[0-9]+-GuardFix\\.apk"))continue;
          display=name.substring("LastPageLite-".length(),name.length()-"-GuardFix.apk".length());
        }else{
          if(!"LastPageLite.apk".equals(name))continue;
          display="v0."+version;
        }
        String url=a.optString("browser_download_url","");
        String digest=a.optString("digest","");
        if(!trustedAssetUrl(url,tag,name)||!validSha256(digest))continue;
        best=new Pick(version,display,url,digest,r.optString("html_url",""));
        break;
      }
    }
    return best;
  }
  static String sha256Hex(byte[] data)throws Exception{
    StringBuilder hex=new StringBuilder();
    for(byte b:MessageDigest.getInstance("SHA-256").digest(data))hex.append(String.format("%02x",b));
    return hex.toString();
  }
}
