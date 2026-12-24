package br.com.campoclaro.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.webkit.JsResult;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.view.View;
import android.graphics.Color;
import android.os.Build;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.util.Xml;
import android.util.Base64;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.io.*;
import java.util.*;
import java.util.zip.*;

public class MainActivity extends Activity {
    private static final int PICK_IMPORT=4101, PICK_EXPORT=4102, PICK_BACKUP_IMPORT=4103, PICK_BACKUP_EXPORT=4104;
    private WebView webView;
    private boolean pageReady=false;
    private String pendingAuthLink=null;
    private String pendingExport="[]";
    private String pendingBackup="{}";

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(247,248,245));
        getWindow().setNavigationBarColor(Color.WHITE);
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.M)getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        webView=new WebView(this); webView.setBackgroundColor(Color.rgb(247,248,245));
        WebSettings settings=webView.getSettings(); settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);settings.setDatabaseEnabled(false);settings.setAllowFileAccess(true);settings.setAllowContentAccess(false);settings.setSaveFormData(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setSupportZoom(false);settings.setBuiltInZoomControls(false);settings.setDisplayZoomControls(false);
        webView.addJavascriptInterface(new FileBridge(),"CampoClaro");
        final boolean cloudBuild="br.com.campoclaro.online".equals(getPackageName());
        if(cloudBuild)receiveAuthLink(getIntent());
        final String entryUrl=cloudBuild?"https://appassets.androidplatform.net/index.html":"file:///android_asset/index.html";
        if(cloudBuild)settings.setAllowFileAccess(false);
        webView.setWebViewClient(new WebViewClient(){
            @Override public void onPageFinished(WebView view,String url){if(allowed(url)){pageReady=true;deliverAuthLink();}}
            private boolean allowed(String url){return entryUrl.equals(url.split("#",2)[0]);}
            @Override public boolean shouldOverrideUrlLoading(WebView view,String url){return !allowed(url);}
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return !allowed(request.getUrl().toString());}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                Uri uri=request.getUrl();
                if(cloudBuild&&"appassets.androidplatform.net".equals(uri.getHost())){
                    String name=uri.getPath();if(name==null||name.contains(".."))return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                    if(name.equals("/"))name="/index.html";
                    try{String mime=name.endsWith(".js")?"application/javascript":name.endsWith(".css")?"text/css":name.endsWith(".png")?"image/png":name.endsWith(".json")?"application/json":"text/html";return new WebResourceResponse(mime,"UTF-8",getAssets().open(name.substring(1)));}catch(IOException ex){return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}
                }
                return null;
            }
        });
        webView.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onJsConfirm(WebView view,String url,String message,final JsResult result){
                new AlertDialog.Builder(MainActivity.this).setTitle("Agro.Dev").setMessage(message)
                    .setPositiveButton("Confirmar",new android.content.DialogInterface.OnClickListener(){public void onClick(android.content.DialogInterface dialog,int which){result.confirm();}})
                    .setNegativeButton("Cancelar",new android.content.DialogInterface.OnClickListener(){public void onClick(android.content.DialogInterface dialog,int which){result.cancel();}})
                    .setOnCancelListener(new android.content.DialogInterface.OnCancelListener(){public void onCancel(android.content.DialogInterface dialog){result.cancel();}}).show();
                return true;
            }
        });
        setContentView(webView);webView.loadUrl(entryUrl);
    }
    private class FileBridge {
        @JavascriptInterface public boolean saveCloudSession(String raw){try{Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,credentialKey());byte[] encrypted=cipher.doFinal((raw==null?"{}":raw).getBytes("UTF-8"));return getSharedPreferences("agro_cloud_session",MODE_PRIVATE).edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).putString("payload",Base64.encodeToString(encrypted,Base64.NO_WRAP)).commit();}catch(Exception e){return false;}}
        @JavascriptInterface public String readCloudSession(){try{android.content.SharedPreferences prefs=getSharedPreferences("agro_cloud_session",MODE_PRIVATE);String iv=prefs.getString("iv",null),payload=prefs.getString("payload",null);if(iv==null||payload==null)return "{}";Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,credentialKey(),new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));return new String(cipher.doFinal(Base64.decode(payload,Base64.NO_WRAP)),"UTF-8");}catch(Exception e){return "{}";}}
        @JavascriptInterface public void chooseExcelFile(){runOnUiThread(new Runnable(){public void run(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet","text/csv","application/csv","application/vnd.ms-excel"});startActivityForResult(i,PICK_IMPORT);}});}
        @JavascriptInterface public void exportReport(String json){pendingExport=json==null?"[]":json;runOnUiThread(new Runnable(){public void run(){Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");i.putExtra(Intent.EXTRA_TITLE,"relatorio-agro-dev.xlsx");startActivityForResult(i,PICK_EXPORT);}});}
        @JavascriptInterface public void exportBackup(String json){pendingBackup=json==null?"{}":json;runOnUiThread(new Runnable(){public void run(){Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");i.putExtra(Intent.EXTRA_TITLE,"agro-dev-backup.json");startActivityForResult(i,PICK_BACKUP_EXPORT);}});}
        @JavascriptInterface public void chooseBackupFile(){runOnUiThread(new Runnable(){public void run(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","text/*","application/octet-stream"});startActivityForResult(i,PICK_BACKUP_IMPORT);}});}
        @JavascriptInterface public boolean saveCredentials(String name,String password){try{if(name==null||name.trim().isEmpty()||password==null||password.length()<6)return false;byte[] plain=(name.trim().replace("\n"," ")+"\n"+password).getBytes("UTF-8");Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,credentialKey());byte[] encrypted=cipher.doFinal(plain);getSharedPreferences("cc_secure_v1",MODE_PRIVATE).edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).putString("payload",Base64.encodeToString(encrypted,Base64.NO_WRAP)).commit();return true;}catch(Exception e){return false;}}
        @JavascriptInterface public boolean verifyPassword(String password){try{String[] values=readCredentials();if(values==null||password==null)return false;return MessageDigest.isEqual(values[1].getBytes("UTF-8"),password.getBytes("UTF-8"));}catch(Exception e){return false;}}
        @JavascriptInterface public String getUserName(){try{String[] values=readCredentials();return values==null?"":values[0];}catch(Exception e){return "";}}
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);receiveAuthLink(intent);deliverAuthLink();}
    private void receiveAuthLink(Intent intent){if(!"br.com.campoclaro.online".equals(getPackageName())||intent==null)return;Uri uri=intent.getData();if(uri!=null&&"agrodev".equals(uri.getScheme())&&"auth".equals(uri.getHost())&&"/callback".equals(uri.getPath())){pendingAuthLink=uri.toString();intent.setData(null);}}
    private void deliverAuthLink(){if(!pageReady||webView==null||pendingAuthLink==null)return;String link=pendingAuthLink;pendingAuthLink=null;webView.evaluateJavascript("window.AgroCloud.handleCallback("+JSONObject.quote(link)+")",null);}
    private SecretKey credentialKey()throws Exception{KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);if(store.containsAlias("campoclaro.credentials.v1"))return(SecretKey)store.getKey("campoclaro.credentials.v1",null);KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");generator.init(new KeyGenParameterSpec.Builder("campoclaro.credentials.v1",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());return generator.generateKey();}
    private String[] readCredentials()throws Exception{android.content.SharedPreferences prefs=getSharedPreferences("cc_secure_v1",MODE_PRIVATE);String ivText=prefs.getString("iv",null),dataText=prefs.getString("payload",null);if(ivText==null||dataText==null)return null;Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,credentialKey(),new GCMParameterSpec(128,Base64.decode(ivText,Base64.NO_WRAP)));String plain=new String(cipher.doFinal(Base64.decode(dataText,Base64.NO_WRAP)),"UTF-8");int split=plain.indexOf('\n');if(split<0)return null;return new String[]{plain.substring(0,split),plain.substring(split+1)};}
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){super.onActivityResult(requestCode,resultCode,data);if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();try{if(requestCode==PICK_IMPORT){String name=fileName(uri).toLowerCase(Locale.ROOT);JSONArray rows=name.endsWith(".csv")?readCsv(uri):readXlsx(uri);callback("onExcelImported",rows.toString());}else if(requestCode==PICK_EXPORT){writeXlsx(uri,new JSONArray(pendingExport));callback("onReportExported","true");}else if(requestCode==PICK_BACKUP_EXPORT){OutputStream out=getContentResolver().openOutputStream(uri);if(out==null)throw new IOException("Não foi possível salvar o backup.");out.write(pendingBackup.getBytes("UTF-8"));out.close();callback("onBackupExported","true");}else if(requestCode==PICK_BACKUP_IMPORT){callback("onBackupImported",JSONObject.quote(readText(uri)));}}catch(Exception ex){callback("onNativeFileError",JSONObject.quote(ex.getMessage()==null?"Não foi possível processar o arquivo.":ex.getMessage()));}}
    private String readText(Uri uri)throws Exception{InputStream in=getContentResolver().openInputStream(uri);if(in==null)throw new IOException("Não foi possível abrir o arquivo.");ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n,total=0;while((n=in.read(buffer))!=-1){total+=n;if(total>20*1024*1024){in.close();throw new IOException("O arquivo de backup é maior que 20 MB.");}out.write(buffer,0,n);}in.close();return new String(out.toByteArray(),"UTF-8");}
    private String fileName(Uri u){try(Cursor c=getContentResolver().query(u,null,null,null,null)){if(c!=null&&c.moveToFirst()){int k=c.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(k>=0)return c.getString(k);}}catch(Exception ignored){}return "arquivo.xlsx";}
    private void callback(String fn,String raw){if(webView!=null)webView.post(new Runnable(){public void run(){webView.evaluateJavascript("window."+fn+"("+raw+")",null);}});}
    private JSONArray readCsv(Uri uri)throws Exception{List<String> lines=new ArrayList<>();BufferedReader reader=new BufferedReader(new InputStreamReader(getContentResolver().openInputStream(uri),"UTF-8"));String line;while((line=reader.readLine())!=null)lines.add(line);reader.close();JSONArray rows=new JSONArray();if(lines.isEmpty())return rows;String head=lines.get(0);char delimiter=countDelimiter(head,'\t')>0?'\t':countDelimiter(head,';')>=2?';':',';for(String text:lines)rows.put(parseCsvLine(text,delimiter));return rows;}
    private int countDelimiter(String line,char delimiter){boolean quoted=false;int count=0;for(int i=0;i<line.length();i++){char c=line.charAt(i);if(c=='"'){if(quoted&&i+1<line.length()&&line.charAt(i+1)=='"'){i++;continue;}quoted=!quoted;}else if(!quoted&&c==delimiter)count++;}return count;}
    private JSONArray parseCsvLine(String line,char delimiter){JSONArray row=new JSONArray();StringBuilder cell=new StringBuilder();boolean quoted=false;for(int i=0;i<line.length();i++){char c=line.charAt(i);if(c=='"'){if(quoted&&i+1<line.length()&&line.charAt(i+1)=='"'){cell.append('"');i++;}else quoted=!quoted;}else if(c==delimiter&&!quoted){row.put(cell.toString().trim());cell.setLength(0);}else cell.append(c);}row.put(cell.toString().replaceFirst("^\\uFEFF","").trim());return row;}
    private JSONArray readXlsx(Uri uri)throws Exception{Map<String,String> shared=new HashMap<>();JSONArray rows=new JSONArray();ZipInputStream z=new ZipInputStream(getContentResolver().openInputStream(uri));ZipEntry e;while((e=z.getNextEntry())!=null){if(e.getName().equals("xl/sharedStrings.xml")){XmlPullParser p=Xml.newPullParser();p.setInput(z,"UTF-8");StringBuilder si=null;int event;while((event=p.next())!=XmlPullParser.END_DOCUMENT){if(event==XmlPullParser.START_TAG&&p.getName().equals("si"))si=new StringBuilder();else if(event==XmlPullParser.START_TAG&&p.getName().equals("t")&&si!=null)si.append(p.nextText());else if(event==XmlPullParser.END_TAG&&p.getName().equals("si")&&si!=null){shared.put(String.valueOf(shared.size()),si.toString());si=null;}}}
      else if(e.getName().matches("xl/worksheets/sheet[0-9]+\\.xml")){XmlPullParser p=Xml.newPullParser();p.setInput(z,"UTF-8");JSONArray row=null;String cellType="",cellRef="",value="";boolean inV=false;int event;while((event=p.next())!=XmlPullParser.END_DOCUMENT){if(event==XmlPullParser.START_TAG){String tag=p.getName();if(tag.equals("row"))row=new JSONArray();else if(tag.equals("c")){cellType=p.getAttributeValue(null,"t");cellRef=p.getAttributeValue(null,"r");value="";}else if(tag.equals("v")||tag.equals("t")){inV=true;value=p.nextText();inV=false;if(tag.equals("t")&&"inlineStr".equals(cellType)){} }}else if(event==XmlPullParser.END_TAG){String tag=p.getName();if(tag.equals("c")&&row!=null){int idx=columnIndex(cellRef);while(row.length()<=idx)row.put("");String v="s".equals(cellType)?shared.getOrDefault(value,""):value;row.put(idx,v);}else if(tag.equals("row")&&row!=null){rows.put(row);row=null;}}}}
      z.closeEntry();}z.close();if(rows.length()==0)throw new IOException("A planilha não contém dados na primeira aba.");return rows;}
    private int columnIndex(String ref){if(ref==null)return 0;int n=0;for(int i=0;i<ref.length()&&Character.isLetter(ref.charAt(i));i++)n=n*26+(Character.toUpperCase(ref.charAt(i))-'A'+1);return Math.max(0,n-1);}
    private void writeXlsx(Uri uri,JSONArray rows)throws Exception{OutputStream out=getContentResolver().openOutputStream(uri);ZipOutputStream z=new ZipOutputStream(out);entry(z,"[Content_Types].xml","<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>");entry(z,"_rels/.rels","<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");entry(z,"xl/workbook.xml","<?xml version=\"1.0\" encoding=\"UTF-8\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Relatorio\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");entry(z,"xl/_rels/workbook.xml.rels","<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>");StringBuilder sheet=new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");for(int r=0;r<rows.length();r++){JSONArray row=rows.optJSONArray(r);if(row==null)continue;sheet.append("<row r=\"").append(r+1).append("\">");for(int c=0;c<row.length();c++){Object v=row.opt(c);String ref=columnName(c+1)+(r+1);if(v instanceof Number)sheet.append("<c r=\"").append(ref).append("\"><v>").append(v).append("</v></c>");else sheet.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(xml(v==null?"":String.valueOf(v))).append("</t></is></c>");}sheet.append("</row>");}sheet.append("</sheetData></worksheet>");entry(z,"xl/worksheets/sheet1.xml",sheet.toString());z.close();}
    private void entry(ZipOutputStream z,String name,String text)throws Exception{z.putNextEntry(new ZipEntry(name));z.write(text.getBytes("UTF-8"));z.closeEntry();}
    private String xml(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;");}
    private String columnName(int n){String s="";while(n>0){n--;s=(char)('A'+n%26)+s;n/=26;}return s;}
    @Override public void onBackPressed(){if(webView!=null&&webView.canGoBack())webView.goBack();else super.onBackPressed();}
}
