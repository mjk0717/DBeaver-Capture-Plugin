package capture;

import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.lang.reflect.InvocationTargetException;
import org.eclipse.core.commands.*;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.jface.wizard.*;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.*;
import org.eclipse.swt.program.Program;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.handlers.HandlerUtil;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.sql.*;
import org.jkiss.dbeaver.ui.dialogs.IWizardPageNavigable;
import org.jkiss.dbeaver.ui.dialogs.MultiPageWizardDialog;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;

public class ExportHandler extends AbstractHandler {
    public Object execute(ExecutionEvent event) throws ExecutionException {
        if (!(HandlerUtil.getActiveEditor(event) instanceof SQLEditor editor)) return null;
        var shell = editor.getSite().getShell();
        var context = editor.getExecutionContext();
        if (context == null || !context.isConnected()) {
            MessageDialog.openInformation(shell,"SQL-Screenshot","먼저 SQL 편집기에서 DB에 연결하세요.");
            return null;
        }
        var selection = (ITextSelection)editor.getViewer().getSelectionProvider().getSelection();
        String doc = editor.getDocument().get();
        var elements = editor.extractScriptQueries(selection.getLength()==0?0:selection.getOffset(),
                selection.getLength()==0?doc.length():selection.getLength(),true,false,true);
        if (elements == null) {
            // 25.0 can open a console before its parser has been initialized.
            editor.reloadSyntaxRules();
            elements = editor.extractScriptQueries(selection.getLength()==0?0:selection.getOffset(),
                    selection.getLength()==0?doc.length():selection.getLength(),true,false,true);
        }
        if (elements == null) {
            MessageDialog.openInformation(shell,"SQL-Screenshot","SQL 편집기 초기화가 끝난 뒤 다시 실행하세요.");
            return null;
        }
        List<Query> list = new ArrayList<>();
        for (int i=0;i<elements.size();i++) {
            if (elements.get(i) instanceof SQLQuery sql) {
                Query query = Query.from(sql,i+1,doc);
                if (query!=null) list.add(query);
            }
        }
        if (list.isEmpty()) {
            MessageDialog.openInformation(shell,"SQL-Screenshot","실행 가능한 SELECT가 없습니다. 변수, 바인드, 변경문, 해석하지 못한 구문은 제외합니다.");
            return null;
        }
        var wizard = new ExportWizard(editor,context,list,elements.size()-list.size());
        new ExportDialog(editor.getSite().getWorkbenchWindow(),wizard).open();
        return null;
    }
}

class ExportDialog extends MultiPageWizardDialog {
    ExportDialog(IWorkbenchWindow parent, ExportWizard wizard) {
        super(parent,wizard);
        addPageChangedListener(event -> updateButtons());
    }

    @Override
    protected Set<PageCompletionMark> getShownCompletionMarks() {
        return EnumSet.of(PageCompletionMark.COMPLETE,PageCompletionMark.ERROR);
    }

    @Override
    protected void createButtonsForButtonBar(Composite parent) {
        createButton(parent,IDialogConstants.BACK_ID,IDialogConstants.BACK_LABEL,false);
        createButton(parent,IDialogConstants.NEXT_ID,IDialogConstants.NEXT_LABEL,true);
        // MultiPageWizardDialog invokes performFinish for OK, not JFace's FINISH_ID.
        createButton(parent,IDialogConstants.OK_ID,"Export",false);
        createButton(parent,IDialogConstants.CANCEL_ID,IDialogConstants.CANCEL_LABEL,false);
    }

    @Override
    public void updateButtons() {
        super.updateButtons();
        Button export=getButton(IDialogConstants.OK_ID);
        if (export!=null && !export.isDisposed()) {
            getShell().setDefaultButton(export.getEnabled() ? export : getButton(IDialogConstants.NEXT_ID));
        }
    }

    @Override
    protected boolean isDisableControlsOnRun() {
        return true;
    }
}

class ExportWizard extends Wizard {
    private static String text(String korean, String english) {
        return Platform.getNL().startsWith("en") ? english : korean;
    }

    private final SQLEditor editor;
    private final DBCExecutionContext context;
    private final List<Query> queries;
    private final int skipped;
    private Table table;
    private Spinner width;
    private Button open, dark;
    private Text folder;
    private Label summary;
    private WizardPage queryPage, outputPage, confirm;
    private final java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userNodeForPackage(ExportWizard.class).node("SQL-Screenshot");

    ExportWizard(SQLEditor editor, DBCExecutionContext context, List<Query> queries, int skipped) {
        this.editor=editor;
        this.context=context;
        this.queries=queries;
        this.skipped=skipped;
        setWindowTitle("SQL-Screenshot");
        setNeedsProgressMonitor(true);
    }
    private WizardPage page(String title,String desc,java.util.function.Consumer<Composite> ui) {
        class Step extends WizardPage implements IWizardPageNavigable {
            Step() { super(title); }

            public boolean isPageApplicable() { return true; }

            public boolean isPageNavigable() {
                // DBeaver creates the controls for each step on its first visit.
                for (var page=getPreviousPage(); page!=null; page=page.getPreviousPage()) {
                    if (page.getControl()==null || !page.isPageComplete()) return false;
                }
                return true;
            }

            public void createControl(Composite parent) {
                Composite c = new Composite(parent,SWT.NONE);
                c.setLayout(new GridLayout(1,false));
                setControl(c);
                ui.accept(c);
            }
            public void setVisible(boolean visible) {
                if (visible && this==confirm) updateSummary();
                super.setVisible(visible);
            }
        }
        WizardPage p = new Step();
        p.setTitle(title);
        p.setDescription(desc);
        addPage(p);
        return p;
    }
    private Button button(Composite c,String title,int style) {
        Button b=new Button(c,style);
        b.setText(title);
        return b;
    }
    public void addPages() {
        queryPage=page("Queries",text("내보낼 SELECT를 선택하세요. 제외된 구문 %d개",
            "Select the queries to export. Skipped statements: %d").formatted(skipped),c->{
            table=new Table(c,SWT.CHECK|SWT.BORDER|SWT.V_SCROLL|SWT.H_SCROLL);
            GridData data=new GridData(SWT.FILL,SWT.FILL,true,true);
            data.widthHint=620;
            data.heightHint=280;
            table.setLayoutData(data);
            for (Query query:queries) {
                TableItem item=new TableItem(table,SWT.NONE);
                item.setData(query);
                item.setText("%03d  %s    %s".formatted(query.number(),query.label(),query.sql().replaceAll("\\s+"," ")));
                item.setChecked(true);
            }
            table.addListener(SWT.Selection,e->queryPage.setPageComplete(!selected().isEmpty()));
            Composite buttons=new Composite(c,SWT.NONE);
            buttons.setLayout(new RowLayout());
            for (boolean checked:new boolean[]{true,false})
                button(buttons,checked?text("전체 선택","Select all"):text("전체 해제","Deselect all"),SWT.PUSH).addListener(SWT.Selection,e->{
                    for (var item:table.getItems()) item.setChecked(checked);
                    queryPage.setPageComplete(checked);
                });
        });
        page("Settings",text("PNG 한 장에 SQL 전체와 결과 최대 10행을 담습니다.",
            "Each PNG includes the full query and up to 10 result rows."),c->{
            new Label(c,SWT.NONE).setText(text("컬럼 하나의 최대 너비 (px)","Maximum column width (px)"));
            width=new Spinner(c,SWT.BORDER);
            width.setValues(prefs.getInt("width",500),80,4000,0,10,100);
            dark=button(c,text("다크 모드로 저장 (Dark mode)","Dark mode"),SWT.CHECK);
            dark.setSelection(prefs.getBoolean("dark",false));
            Label hint=new Label(c,SWT.WRAP);
            hint.setLayoutData(new GridData(SWT.FILL,SWT.TOP,true,false));
            hint.setText(text("해제하면 현재 편집기 테마를 따릅니다. DBeaver 설정은 변경하지 않습니다.\nSQL 실행 오류는 별도 이미지로 저장하고 계속 진행합니다.",
                "Clear this option to use the current editor theme. DBeaver settings stay unchanged.\nIf a query fails, the error is saved as a PNG and export continues."));
        });
        outputPage=page("Output",text("파일명은 순번과 첫 주석 또는 테이블명으로 정합니다. 중복 파일에는 번호를 붙입니다.",
            "Files are numbered and named after the first SQL comment or table. Existing files are preserved."),c->{
            folder=new Text(c,SWT.BORDER);
            folder.setLayoutData(new GridData(SWT.FILL,SWT.CENTER,true,false));
            folder.addModifyListener(e->outputPage.setPageComplete(!folder.getText().isBlank()));
            folder.setText(prefs.get("dir",Path.of(System.getProperty("user.home"),"SQL-Screenshot").toString()));
            button(c,text("폴더 선택...","Browse..."),SWT.PUSH).addListener(SWT.Selection,e->{
                DirectoryDialog dialog=new DirectoryDialog(getShell());
                dialog.setFilterPath(folder.getText());
                String path=dialog.open();
                if(path!=null)folder.setText(path);
            });
            open=button(c,text("완료 후 폴더 열기","Open folder after export"),SWT.CHECK);
            open.setSelection(prefs.getBoolean("open",true));
        });
        confirm=page("Confirm",text("Export를 누르면 현재 연결에서 선택한 SQL을 실행합니다.",
            "Click Export to run the selected queries on the active connection."),c->{
            summary=new Label(c,SWT.WRAP);
            summary.setLayoutData(new GridData(SWT.FILL,SWT.FILL,true,true));
        });
    }
    private List<Query> selected() {
        return Arrays.stream(table.getItems()).filter(TableItem::getChecked).map(i->(Query)i.getData()).toList();
    }
    private void updateSummary() {
        String theme=dark.getSelection()?text("다크 모드","Dark mode"):text("현재 편집기 테마","Editor theme");
        summary.setText(text("연결: %s\n%d개 SELECT · 최대 10행 · PNG\n저장 폴더: %s\n최대 컬럼 너비 %d px · %s",
            "Connection: %s\nSelected queries: %d · Up to 10 rows · PNG\nOutput folder: %s\nMaximum column width: %d px · %s")
            .formatted(context.getDataSource().getContainer().getName(),selected().size(),folder.getText().strip(),width.getSelection(),theme)
            +"\n\n"+text("SELECT 안의 함수도 데이터를 변경할 수 있습니다. 신뢰하는 쿼리와 읽기 전용 계정을 권장합니다.\n이미지에는 SQL, 조회 값, 오류 메시지가 그대로 포함됩니다.",
                "Functions in SELECT statements can modify data. Use trusted queries and a read-only account.\nImages include SQL, results, and error messages without redaction."));
    }
    public boolean canFinish() {
        return confirm!=null && getContainer().getCurrentPage()==confirm && super.canFinish();
    }
    public boolean performFinish() {
        if (!canFinish() || editor.getExecutionContext()!=context || !context.isConnected()) return false;
        var tasks=selected();
        int cap=width.getSelection();
        boolean forceDark=dark.getSelection();
        var display=getShell().getDisplay();
        List<String> errors=new ArrayList<>();
        try {
            Path dir=Path.of(folder.getText().strip()).toAbsolutePath();
            Files.createDirectories(dir);
            prefs.put("dir",dir.toString());
            prefs.putInt("width",cap);
            prefs.putBoolean("dark",forceDark);
            prefs.putBoolean("open",open.getSelection());
            getContainer().run(true,true,monitor->{
                monitor.beginTask("SQL-Screenshot",tasks.size());
                try {
                    for(Query task:tasks) {
                        if(monitor.isCanceled())throw new InterruptedException();
                        monitor.subTask(task.label());
                        try {
                            String failure=Capture.export(editor,context,task,dir,cap,display,monitor,forceDark);
                            if(failure!=null)errors.add(task.number()+" · "+failure);
                        } catch(InterruptedException e) { throw e; }
                        catch(Exception e) { errors.add(task.number()+" · 저장 실패 · "+e); }
                        monitor.worked(1);
                    }
                } finally {monitor.done();}
            });
            if(!errors.isEmpty())MessageDialog.openWarning(getShell(),"SQL-Screenshot",String.join("\n",errors));
            if(open.getSelection())Program.launch(dir.toString());
            return true;
        } catch(InterruptedException e) { return false; }
        catch(Exception e) {
            MessageDialog.openError(getShell(),"SQL-Screenshot",String.valueOf(e instanceof InvocationTargetException?e.getCause():e));
            return false;
        }
    }
}
