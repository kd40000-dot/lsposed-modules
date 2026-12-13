package io.github.smartbookphrase;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The installed module, not Smart Book's process, requests Noesis Dev's normal
 * dangerous database permission. No exported service or generic API proxy.
 * No collection write occurs before the user's explicit destination confirmation.
 */
public final class NoesisDirectExportActivity extends Activity {
    private static final int REQUEST_PERMISSION=23;
    private static final int PAD=16;
    private static final Uri API=Uri.parse("content://"+NoesisDirectPolicy.AUTHORITY);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout form;
    private TextView status;
    private Spinner deckPicker,modelPicker,frontPicker,backPicker;
    private Button submit;
    private List<Entry> entries=Collections.emptyList();
    private List<Deck> decks=Collections.emptyList();
    private List<Model> models=Collections.emptyList();
    private boolean busy;
    private boolean destroyed;
    private static final class Entry {
        final String front,back;
        Entry(String a,String b){front=a;back=b;}
    }
    private static final class Deck {
        final long id;final String name;
        Deck(long id,String name){this.id=id;this.name=name;}
        @Override public String toString(){return name;}
    }
    private static final class Model {
        final long id;final String name;final String[] fields;
        Model(long id,String name,String[] fields){this.id=id;this.name=name;this.fields=fields;}
        @Override public String toString(){return name;}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        setTitle("Export to Noesis Dev");
        Intent intent=getIntent();
        Uri uri=intent==null?null:intent.getData();
        if(uri==null || !NoesisDirectPolicy.trustedRequest(getCallingPackage(),intent.getAction(),uri.getScheme(),uri.getAuthority())){
            setResult(RESULT_CANCELED);finish();return;
        }
        // Block taps on this activity obscured by other apps on supported Android versions.
        if(android.os.Build.VERSION.SDK_INT>=31)getWindow().setHideOverlayWindows(true);
        buildBase();
        if(state!=null && state.getBoolean("exportStarted")){
            status.setText("An export was interrupted. Check Noesis Dev before starting another export.");
            return;
        }
        worker.execute(()->{
            try{
                List<Entry> loaded=read(uri);
                runOnUiThread(()->{
                    if(destroyed)return;entries=loaded;
                    if(entries.isEmpty()){status.setText("No selected dictionary entries with definitions.");return;}
                    status.setText(entries.size()+" selected dictionary entries");
                    authorize();
                });
            }catch(Exception e){failure("Unable to read the selected Smart Book entries.",e);}
        });
    }
    private void buildBase(){
        ScrollView scroll=new ScrollView(this);
        form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(PAD*getResources().getDisplayMetrics().density);
        form.setPadding(p,p,p,p);
        scroll.addView(form);
        setContentView(scroll);
        TextView title=new TextView(this);title.setText("Export to Noesis Dev");title.setTextSize(24);
        form.addView(title);
        status=new TextView(this);status.setPadding(0,p,0,p);status.setText("Reading selected dictionary entries…");
        form.addView(status);
    }
    private List<Entry> read(Uri uri)throws Exception{
        List<Entry> result=new ArrayList<>();
        byte[] buffer=new byte[8192];
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(InputStream in=getContentResolver().openInputStream(uri)){
            if(in==null)throw new IllegalStateException("Missing input");
            int n;while((n=in.read(buffer))!=-1){
                if(out.size()+n>NoesisDirectPolicy.MAX_BYTES)throw new IllegalArgumentException("Export too large");
                out.write(buffer,0,n);
            }
        }
        JSONArray payload=new JSONArray(new String(out.toByteArray(),StandardCharsets.UTF_8));
        if(payload.length()>NoesisDirectPolicy.MAX_ROWS)throw new IllegalArgumentException("Too many entries");
        for(int i=0;i<payload.length();i++){
            JSONObject row=payload.getJSONObject(i);
            String front=row.getString("front"),back=row.getString("back");
            if(front.trim().isEmpty() || back.trim().isEmpty())throw new IllegalArgumentException("Empty entry");
            // Validate field content before showing the export confirmation.
            NoesisDirectPolicy.html(front);NoesisDirectPolicy.html(back);
            result.add(new Entry(front,back));
        }
        return result;
    }
    private void authorize(){
        try{
            android.content.pm.ProviderInfo provider=getPackageManager().resolveContentProvider(NoesisDirectPolicy.AUTHORITY,0);
            if(provider==null || !NoesisDirectPolicy.PACKAGE.equals(provider.packageName)){
                status.setText("Noesis Dev is unavailable. Install and open it first.");return;
            }
        }catch(Exception e){failure("Noesis Dev is unavailable.",e);return;}
        if(checkSelfPermission(NoesisDirectPolicy.PERMISSION)==PackageManager.PERMISSION_GRANTED){
            loadChoices();return;
        }
        new AlertDialog.Builder(this).setTitle("Noesis Dev permission")
            .setMessage("Allow Smart Book Phrase Learning to access the Noesis Dev collection so it can list decks and note types and add your selected vocabulary. Nothing is added until you confirm the export.")
            .setNegativeButton("Cancel",(d,w)->finish())
            .setPositiveButton("Continue",(d,w)->requestPermissions(new String[]{NoesisDirectPolicy.PERMISSION},REQUEST_PERMISSION))
            .setOnCancelListener(d->finish()).show();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);
        if(request!=REQUEST_PERMISSION)return;
        if(grants.length==1 && grants[0]==PackageManager.PERMISSION_GRANTED)loadChoices();
        else status.setText("Noesis Dev database permission was not granted. No notes were added.");
    }
    private Uri path(String p){return API.buildUpon().appendEncodedPath(p).build();}
    private List<Deck> readDecks(){
        List<Deck> out=new ArrayList<>();
        try(Cursor c=getContentResolver().query(path("decks"),new String[]{"deck_id","deck_name","deck_dyn"},null,null,null)){
            if(c==null)throw new IllegalStateException("No deck list");
            while(c.moveToNext())if(NoesisDirectPolicy.normalDeck(c.getString(2)))
                out.add(new Deck(c.getLong(0),c.getString(1)));
        }
        out.sort(Comparator.comparing(x->x.name,String.CASE_INSENSITIVE_ORDER));
        return out;
    }
    private List<Model> readModels(){
        List<Model> out=new ArrayList<>();
        try(Cursor c=getContentResolver().query(path("models"),new String[]{"_id","name","field_names","type"},null,null,null)){
            if(c==null)throw new IllegalStateException("No note type list");
            while(c.moveToNext()){
                String names=c.getString(2);
                if(c.getInt(3)!=0 || names==null)continue; // only ordinary note types, not cloze
                String[] fields=names.split("\u001f",-1);
                if(fields.length>=2)out.add(new Model(c.getLong(0),c.getString(1),fields));
            }
        }
        out.sort(Comparator.comparing(x->x.name,String.CASE_INSENSITIVE_ORDER));
        return out;
    }
    private void loadChoices(){
        status.setText("Reading Noesis Dev decks and note types…");
        worker.execute(()->{
            try{
                List<Deck> ds=readDecks();List<Model> ms=readModels();
                runOnUiThread(()->{
                    if(destroyed)return;
                    decks=ds;models=ms;
                    if(ds.isEmpty() || ms.isEmpty()){
                        status.setText("Create a regular deck and a note type with at least two fields in Noesis Dev first.");return;
                    }
                    showChoices();
                });
            }catch(Exception e){failure("Unable to read Noesis Dev. Check that the collection is open and permission is granted.",e);}
        });
    }
    private <T> Spinner picker(String label,List<T> values){
        TextView text=new TextView(this);text.setText(label);text.setTextSize(15);form.addView(text);
        Spinner spinner=new Spinner(this,Spinner.MODE_DROPDOWN);
        setOptions(spinner,values);
        form.addView(spinner);return spinner;
    }
    private <T> void setOptions(Spinner spinner,List<T> values){
        ArrayAdapter<T> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(a);
    }
    private void showChoices(){
        status.setText(entries.size()+" selected entries · Direct collection export");
        deckPicker=picker("Deck",decks);
        modelPicker=picker("Note type",models);
        frontPicker=picker("Word / question field",Collections.<String>emptyList());
        backPicker=picker("Definition / answer field",Collections.<String>emptyList());
        modelPicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> p){}
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){
                Model m=models.get(pos);
                setOptions(frontPicker,Arrays.asList(m.fields));setOptions(backPicker,Arrays.asList(m.fields));
                frontPicker.setSelection(0);backPicker.setSelection(1);
            }
        });
        int basic=0;for(int i=0;i<models.size();i++)if("Basic".equalsIgnoreCase(models.get(i).name)){basic=i;break;}
        modelPicker.setSelection(basic);
        Model m=models.get(basic);setOptions(frontPicker,Arrays.asList(m.fields));setOptions(backPicker,Arrays.asList(m.fields));
        frontPicker.setSelection(0);backPicker.setSelection(1);
        TextView note=new TextView(this);note.setText("Other fields are left empty. Exact duplicate notes of this type are skipped; existing notes are never updated. All distinct saved definitions are retained together.");
        form.addView(note);
        submit=new Button(this);submit.setText("Export to Noesis Dev");submit.setFilterTouchesWhenObscured(true);
        form.addView(submit);submit.setOnClickListener(v->confirm());
        Button cancel=new Button(this);cancel.setText("Cancel");cancel.setOnClickListener(v->{if(!busy)finish();});form.addView(cancel);
    }
    private void confirm(){
        if(busy)return;
        Deck deck=(Deck)deckPicker.getSelectedItem();Model model=(Model)modelPicker.getSelectedItem();
        int front=frontPicker.getSelectedItemPosition(),back=backPicker.getSelectedItemPosition();
        if(deck==null || model==null || front<0 || back<0 || front==back){
            status.setText("Choose a deck, note type and two distinct fields.");return;
        }
        new AlertDialog.Builder(this).setTitle("Export "+entries.size()+" entries?")
            .setMessage("Deck: "+deck.name+"\nNote type: "+model.name+"\n"+
                model.fields[front]+" ← Word\n"+model.fields[back]+" ← Definition\n\nExact duplicates will be skipped.")
            .setNegativeButton("Cancel",null).setPositiveButton("Export",(d,w)->write(deck,model,front,back)).show();
    }
    private boolean duplicate(long mid,String fields){
        try(Cursor c=getContentResolver().query(path("notes_v2"),new String[]{"_id"},"mid=? AND flds=?",
                new String[]{Long.toString(mid),fields},null)){
            if(c==null)throw new IllegalStateException("Duplicate lookup unavailable");
            return c.moveToFirst();
        }
    }
    private void write(Deck deck,Model model,int front,int back){
        if(busy)return;
        busy=true;submit.setEnabled(false);deckPicker.setEnabled(false);modelPicker.setEnabled(false);
        frontPicker.setEnabled(false);backPicker.setEnabled(false);
        status.setText("Exporting directly to Noesis Dev…");
        worker.execute(()->{
            int added=0,skipped=0;
            try{
                // Recheck target and mapping before any collection write.
                boolean validDeck=false,validModel=false;
                for(Deck d:readDecks())if(d.id==deck.id && d.name.equals(deck.name))validDeck=true;
                for(Model m:readModels())if(m.id==model.id && Arrays.equals(m.fields,model.fields))validModel=true;
                if(!validDeck || !validModel)throw new IllegalStateException("Destination changed");
                List<String> prepared=new ArrayList<>();
                for(Entry e:entries)prepared.add(NoesisDirectPolicy.fields(model.fields.length,front,back,e.front,e.back));
                Uri dest=path("notes").buildUpon().appendQueryParameter("deckId",Long.toString(deck.id)).build();
                // One note per API call: exact completion accounting and no blind retry
                // after a partial bulk operation. Noesis owns card creation/deck assignment.
                for(String flds:prepared){
                    if(duplicate(model.id,flds)){skipped++;continue;}
                    ContentValues cv=new ContentValues();
                    cv.put("mid",model.id);cv.put("flds",flds);cv.put("tags","");
                    int n=getContentResolver().bulkInsert(dest,new ContentValues[]{cv});
                    if(n!=1)throw new IllegalStateException("Unexpected inserted count: "+n);
                    added++;
                }
                finishResult(added,skipped,null);
            }catch(Exception e){finishResult(added,skipped,e);}
        });
    }
    private void finishResult(int added,int skipped,Exception error){
        runOnUiThread(()->{
            if(destroyed)return;
            busy=false;
            String message=added+" notes added · "+skipped+" exact duplicates skipped";
            if(error!=null)message+="\nExport stopped. Check Noesis Dev before retrying; the last API call may have partially completed.";
            status.setText(message);
            if(error==null)setResult(RESULT_OK);
            new AlertDialog.Builder(this).setTitle(error==null?"Export complete":"Export stopped").setMessage(message)
                .setPositiveButton("Done",(d,w)->finish()).setOnCancelListener(d->finish()).show();
        });
    }
    private void failure(String message,Exception e){
        android.util.Log.w("SmartBookPhrase","Noesis direct export: "+e.getClass().getSimpleName());
        runOnUiThread(()->{if(!destroyed)status.setText(message);});
    }
    @Override public void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putBoolean("exportStarted",busy);}
    @Override public void onBackPressed(){if(!busy)super.onBackPressed();}
    @Override public void onDestroy(){destroyed=true;worker.shutdown();super.onDestroy();}
}
